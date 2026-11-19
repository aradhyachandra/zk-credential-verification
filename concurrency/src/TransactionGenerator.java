import java.util.*;

/**
 * TransactionGenerator — builds the genesis state and generates blocks of CredentialRegistry transactions
 * (addIssuer, commitCredential, verifyProof, revokeCredential) with an EXACT conflict percentage.
 *
 * Genesis state (contract constructor + history):
 *   - POOL universities 0xUNIV_0000.. are authorised issuers, each with one committed credential C_i
 *   - one heavily used university 0xUNIV_HOT with HOT_CREDS committed credentials HC_0..
 *
 * Conflict model (two transactions conflict iff they access the same storage slot and at least one writes it,
 * the definition used by Anjana et al.). Only the contract's own four mappings exist, so conflicts come from
 * real contract semantics:
 *   k = round(conflict% x N) transactions form the conflict group; all act on 0xUNIV_HOT:
 *     addIssuer(0xUNIV_HOT)            W isIssuer[HOT]                 (re-authorisation)
 *     commitCredential by 0xUNIV_HOT   R isIssuer[HOT]                 -> conflicts with addIssuer(HOT)
 *     revokeCredential(HC_j) by HOT    R issuerOf[HC_j], RW revoked[HC_j]
 *     verifyProof(HC_j) by employers   R revoked[HC_j]                 -> conflicts with the revoke of HC_j
 *   (verifies are spread over the credentials being revoked in this block, so every group member conflicts
 *    with at least one other once the group has >= 4 transactions; the miner's commit order decides whether a
 *    verify sees its credential before or after revocation, and the Block Graph makes validators agree.)
 *   The remaining N-k transactions each use a DIFFERENT university / credential / employer / nonce, so they
 *   touch disjoint slots and never conflict.
 * The real conflict % is re-measured from the executed read/write sets (BlockGraph.conflictPercent).
 */
public class TransactionGenerator {

    public static final String[] FUNCTIONS =
            {"commitCredential", "verifyProof", "revokeCredential", "addIssuer"};

    public static final int    POOL      = 1500;
    public static final int    HOT_CREDS = 400;
    public static final String HOT       = "0xUNIV_HOT";
    public static final long   PROOF_VALIDITY = 3600;          // employer request valid for 1 hour
    public static final String THRESHOLD = "800";              // GPA >= 8.00 (scaled by 100, as on-chain)

    private static final int[] DEGREES = {1, 2, 3};            // B.Tech, M.Tech, PhD (as in the circuit)

    private final Random rng;
    private int nextUnique = 0;      // next unused university / credential index
    private int studentCounter = 0;

    public TransactionGenerator(long seed) {
        this.rng = new Random(seed);
    }

    // ------------------------------------------------------------------ //
    //  Genesis state                                                      //
    // ------------------------------------------------------------------ //

    public static String uni(int i) { return String.format("0xUNIV_%04d", i); }

    /** Commitment of pre-existing credential i (computed off-chain by its university). */
    static String genesisCommitment(String tag, int i) {
        String sid  = "GEN" + tag + i;
        String deg  = Integer.toString(DEGREES[i % DEGREES.length]);
        String gpa  = Integer.toString(600 + (i * 37 % 400));
        String salt = Crypto.sha256Hex("salt|" + tag + i).substring(0, 32);
        return CredentialRegistry.commitmentOf(sid, deg, gpa, salt);
    }

    public static String genesisCommitment(int i) { return genesisCommitment("U", i); }
    public static String hotCommitment(int i)     { return genesisCommitment("H", i); }

    public static SharedState genesisState() {
        SharedState s = new SharedState();
        for (int i = 0; i < POOL; i++) {
            s.put(CredentialRegistry.isIssuerKey(uni(i)), Boolean.TRUE);
            s.put(CredentialRegistry.issuerOfKey(genesisCommitment(i)), uni(i));
        }
        s.put(CredentialRegistry.isIssuerKey(HOT), Boolean.TRUE);
        for (int i = 0; i < HOT_CREDS; i++) {
            s.put(CredentialRegistry.issuerOfKey(hotCommitment(i)), HOT);
        }
        return s;
    }

    // ------------------------------------------------------------------ //
    //  Block generation                                                   //
    // ------------------------------------------------------------------ //

    /** Honest block of {@code n} transactions with the given conflict percentage. */
    public List<Transaction> generate(int n, int conflictPct) {
        return generate(n, conflictPct, 0);
    }

    /**
     * @param n                    total transactions (split evenly over the 4 functions)
     * @param conflictPct          % of transactions placed in the conflict group
     * @param maliciousPerFunction attack transactions injected per function (Component 3 dataset only)
     */
    public List<Transaction> generate(int n, int conflictPct, int maliciousPerFunction) {
        int[] perFn = new int[4];
        for (int f = 0; f < 4; f++) perFn[f] = n / 4;
        perFn[0] += n % 4;                                   // extras -> commitCredential

        int k = (int) Math.round(n * conflictPct / 100.0);   // size of the conflict group
        int[] hotFn = splitEvenly(k, perFn);
        int hotRevokes = Math.max(1, hotFn[2]);              // credentials HC_0..HC_{R-1} revoked in this block

        List<Draft> drafts = new ArrayList<>(n);
        List<Draft> copies = new ArrayList<>();              // replays / front-runs, placed later
        int hotRevokeIdx = 0, hotVerifyIdx = 0;

        for (int f = 0; f < 4; f++) {
            String fn = FUNCTIONS[f];
            for (int i = 0; i < perFn[f]; i++) {
                if (i < hotFn[f]) {
                    int j = fn.equals("revokeCredential") ? hotRevokeIdx++
                          : fn.equals("verifyProof")      ? (hotVerifyIdx++ % hotRevokes) : 0;
                    drafts.add(hotTx(fn, j));
                } else if (i < hotFn[f] + maliciousPerFunction) {
                    Draft d = maliciousTx(fn, i - hotFn[f]);
                    if (d.copyOf != null) copies.add(d); else drafts.add(d);
                } else {
                    drafts.add(uniqueTx(fn));
                }
            }
        }

        Collections.shuffle(drafts, rng);

        // Replay: an observer re-submits an honest proof AFTER it was used.
        // Front-run: an observer copies an honest proof from the mempool and submits it BEFORE the employer.
        for (Draft r : copies) {
            List<Integer> honestVerifies = new ArrayList<>();
            for (int i = 0; i < drafts.size(); i++) {
                Draft d = drafts.get(i);
                if (d.fn.equals("verifyProof") && !d.hot && d.label.equals("honest") && !d.copied) honestVerifies.add(i);
            }
            int src = honestVerifies.get(rng.nextInt(honestVerifies.size()));
            drafts.get(src).copied = true;
            r.data.putAll(drafts.get(src).data);
            int pos = r.copyOf.equals("replay")
                    ? src + 1 + rng.nextInt(drafts.size() - src)        // strictly after the original
                    : rng.nextInt(src + 1);                             // before the original
            drafts.add(pos, r);
        }

        List<Transaction> out = new ArrayList<>(drafts.size());
        int id = 1;
        for (Draft d : drafts) {
            out.add(new Transaction(String.format("TX-%04d", id++), d.sender, d.fn, d.data, d.hot, d.label));
        }
        return out;
    }

    /** Spread k over the 4 functions as evenly as possible (verify/revoke first for remainders). */
    private static int[] splitEvenly(int k, int[] cap) {
        int[] h = new int[4];
        int[] order = {1, 2, 0, 3};
        int left = k;
        while (left > 0) {
            boolean placed = false;
            for (int f : order) {
                if (left > 0 && h[f] < cap[f]) { h[f]++; left--; placed = true; }
            }
            if (!placed) break;
        }
        return h;
    }

    // ------------------------------------------------------------------ //
    //  Transaction drafts                                                 //
    // ------------------------------------------------------------------ //

    private static final class Draft {
        String fn, sender, label, copyOf;        // copyOf: "replay" / "frontrun" for copied proofs
        Map<String, Object> data = new LinkedHashMap<>();
        boolean hot, copied;
    }

    private Draft draft(String fn, String sender, boolean hot, String label) {
        Draft d = new Draft();
        d.fn = fn; d.sender = sender; d.hot = hot; d.label = label;
        return d;
    }

    /** University computes Poseidon(studentId, degree, GPA×100, salt) off-chain; only the commitment is sent. */
    private void newCommitment(Draft d) {
        String sid  = String.format("STU%05d", 10000 + studentCounter++);
        String deg  = Integer.toString(DEGREES[rng.nextInt(DEGREES.length)]);
        String gpa  = Integer.toString(600 + rng.nextInt(401));
        String salt = randomHex(16);
        d.data.put("commitment", CredentialRegistry.commitmentOf(sid, deg, gpa, salt));
    }

    /** The student's proof for this employer's request (threshold, nonce, employer address, expiry). */
    private void proofFor(Draft d, String commitment, long expiry) {
        String nonce = randomHex(16);
        String exp = Long.toString(expiry);
        d.data.put("commitment", commitment);
        d.data.put("threshold",  THRESHOLD);
        d.data.put("nonce",      nonce);
        d.data.put("expiry",     exp);
        d.data.put("proof",      CredentialRegistry.expectedProof(commitment, THRESHOLD, nonce, d.sender, exp));
    }

    private long validUntil() { return CredentialRegistry.blockTimestamp + PROOF_VALIDITY; }

    /** Transaction in the conflict group — shares state of 0xUNIV_HOT. */
    private Draft hotTx(String fn, int j) {
        switch (fn) {
            case "commitCredential": {
                Draft d = draft(fn, HOT, true, "honest");
                newCommitment(d);
                return d;
            }
            case "verifyProof": {
                Draft d = draft(fn, "0xEMP_" + randomHex(3), true, "honest");
                proofFor(d, hotCommitment(j), validUntil());
                return d;
            }
            case "revokeCredential": {
                Draft d = draft(fn, HOT, true, "honest");
                d.data.put("commitment", hotCommitment(j));
                return d;
            }
            default: {
                Draft d = draft(fn, CredentialRegistry.ADMIN, true, "honest");
                d.data.put("university", HOT);
                return d;
            }
        }
    }

    /** Conflict-free transaction — uses its own university / credential / employer / nonce. */
    private Draft uniqueTx(String fn) {
        int i = nextUnique++;
        switch (fn) {
            case "commitCredential": {
                Draft d = draft(fn, uni(i), false, "honest");
                newCommitment(d);
                return d;
            }
            case "verifyProof": {
                Draft d = draft(fn, "0xEMP_" + randomHex(3), false, "honest");
                proofFor(d, genesisCommitment(i), validUntil());
                return d;
            }
            case "revokeCredential": {
                Draft d = draft(fn, uni(i), false, "honest");
                d.data.put("commitment", genesisCommitment(i));
                return d;
            }
            default: {
                Draft d = draft(fn, CredentialRegistry.ADMIN, false, "honest");
                d.data.put("university", String.format("0xUNIV_NEW_%04d", i));
                return d;
            }
        }
    }

    /** Attack transactions — the same cases as the Sepolia end-to-end test; all must REVERT. */
    private Draft maliciousTx(String fn, int j) {
        int i = nextUnique++;
        String eve = "0xEVE_" + randomHex(3);
        switch (fn) {
            case "commitCredential": {
                if (j % 4 == 1) {
                    Draft d = draft(fn, uni(i), false, "malicious: duplicate commitment");
                    d.data.put("commitment", genesisCommitment(i));
                    return d;
                }
                if (j % 4 == 2) {
                    Draft d = draft(fn, uni(i), false, "malicious: empty commitment");
                    d.data.put("commitment", "0");
                    return d;
                }
                Draft d = draft(fn, eve, false, "malicious: not an issuer");
                newCommitment(d);
                return d;
            }
            case "verifyProof": {
                switch (j % 4) {
                    case 0: {
                        Draft d = draft(fn, "0xEMP_" + randomHex(3), false, "malicious: tampered proof");
                        proofFor(d, genesisCommitment(i), validUntil());
                        d.data.put("proof", randomHex(16));
                        return d;
                    }
                    case 1: {
                        Draft d = draft(fn, eve, false, "malicious: replayed proof");
                        d.copyOf = "replay";
                        return d;
                    }
                    case 2: {
                        Draft d = draft(fn, eve, false, "malicious: front-run (copied proof)");
                        d.copyOf = "frontrun";
                        return d;
                    }
                    default: {
                        Draft d = draft(fn, "0xEMP_" + randomHex(3), false, "malicious: expired proof");
                        proofFor(d, genesisCommitment(i), CredentialRegistry.blockTimestamp - 10);
                        return d;
                    }
                }
            }
            case "revokeCredential": {
                if (j % 4 == 1) {
                    Draft d = draft(fn, uni(i), false, "malicious: unknown commitment");
                    d.data.put("commitment", randomHex(12));
                    return d;
                }
                Draft d = draft(fn, uni(i), false, "malicious: not original issuer");
                d.data.put("commitment", genesisCommitment(nextUnique++));
                return d;
            }
            default: {
                if (j % 4 == 1) {
                    Draft d = draft(fn, CredentialRegistry.ADMIN, false, "malicious: zero address");
                    d.data.put("university", CredentialRegistry.ZERO_ADDRESS);
                    return d;
                }
                Draft d = draft(fn, eve, false, "malicious: non-admin addIssuer");
                d.data.put("university", "0xEVE_UNIV");
                return d;
            }
        }
    }

    private String randomHex(int bytes) {
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (int i = 0; i < bytes; i++) sb.append(String.format("%02x", rng.nextInt(256)));
        return sb.toString();
    }
}
