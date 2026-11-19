/**
 * CredentialRegistry — Java model of contracts/CredentialRegistry.sol (the contract deployed on Sepolia).
 *
 * Same storage, same functions, same require() checks in the same order and the same revert messages:
 *
 *   mapping(address => bool)    isIssuer;     key "isIssuer:<addr>"
 *   mapping(uint256 => address) issuerOf;     key "issuerOf:<commitment>"
 *   mapping(uint256 => bool)    revoked;      key "revoked:<commitment>"
 *   mapping(uint256 => bool)    usedNonces;   key "usedNonces:<nonce>"
 *
 *   addIssuer(university)                     onlyAdmin, non-zero address
 *   commitCredential(commitment)              onlyIssuer, non-zero, not already committed
 *   verifyProof(proof, commitment, threshold, nonce, expiry)
 *                                             not expired, known, not revoked, nonce unused,
 *                                             proof valid for (commitment, threshold, nonce, msg.sender, expiry)
 *   revokeCredential(commitment)              known, only the original issuer, not already revoked
 *
 * A failed require() REVERTS: the call changes no state (the executors discard its writes).
 * The commitment Poseidon(studentId, degree, GPA×100, salt) is computed off-chain by the university,
 * exactly as on Sepolia; the contract only stores it.
 *
 * Simplification: the Groth16 pairing check is modelled. An honest proof is
 * H("groth16" | commitment | threshold | nonce | verifier | expiry), which only a holder of the credential
 * can produce in the real system; any change to those public inputs (another caller, another threshold,
 * a tampered proof) makes it invalid, matching the real verifier's behaviour. Its CPU cost is charged
 * through TxWorkSimulator in proportion to the gas the real call uses.
 *
 * The contract only touches state through a StateView, so the same code runs under the sequential
 * executor, the optimistic concurrent miner (TxContext) and the Block-Graph validator.
 */
public final class CredentialRegistry {

    /** Contract owner (msg.sender of the constructor). */
    public static final String ADMIN = "0xADMIN";
    public static final String ZERO_ADDRESS = "0x0000000000000000000000000000000000000000";

    /**
     * block.timestamp of the block being executed. Set by the caller before a block is executed and
     * only read during execution (all transactions of a block see the same timestamp, as on Ethereum).
     */
    static volatile long blockTimestamp = 1_800_000_000L;

    private CredentialRegistry() {}

    // ------------------------------------------------------------------ //
    //  Storage keys: one prefix per Solidity mapping                      //
    // ------------------------------------------------------------------ //

    static String isIssuerKey(String addr)    { return "isIssuer:"   + addr; }
    static String issuerOfKey(String c)       { return "issuerOf:"   + c;    }
    static String revokedKey(String c)        { return "revoked:"    + c;    }
    static String usedNonceKey(String nonce)  { return "usedNonces:" + nonce; }

    /** Off-chain commitment (SHA-256 stands in for Poseidon; the contract treats it as an opaque uint256). */
    public static String commitmentOf(String studentId, String degree, String gpaX100, String salt) {
        return Crypto.sha256Hex(studentId + "|" + degree + "|" + gpaX100 + "|" + salt).substring(0, 24);
    }

    /** The only proof that verifies for these public inputs (stand-in for a Groth16 proof). */
    public static String expectedProof(String commitment, String threshold, String nonce,
                                       String verifier, String expiry) {
        return Crypto.sha256Hex("groth16|" + commitment + "|" + threshold + "|" + nonce + "|"
                                + verifier + "|" + expiry).substring(0, 32);
    }

    // ------------------------------------------------------------------ //
    //  Dispatcher                                                         //
    // ------------------------------------------------------------------ //

    public static Receipt execute(Transaction tx, StateView s) {
        // Every transaction pays the intrinsic cost (signature recovery of msg.sender, 21,000 gas).
        TxWorkSimulator.work(tx.getTxId() + tx.getSender(), TxWorkSimulator.INTRINSIC);
        switch (tx.getFunctionName()) {
            case "addIssuer":        return addIssuer(tx, s);
            case "commitCredential": return commitCredential(tx, s);
            case "verifyProof":      return verifyProof(tx, s);
            case "revokeCredential": return revokeCredential(tx, s);
            default:                 return Receipt.revert(tx.getTxId(), "unknown function " + tx.getFunctionName());
        }
    }

    // ------------------------------------------------------------------ //
    //  addIssuer — onlyAdmin                                              //
    // ------------------------------------------------------------------ //

    static Receipt addIssuer(Transaction tx, StateView s) {
        if (!ADMIN.equals(tx.getSender()))      return Receipt.revert(tx.getTxId(), "onlyAdmin");
        String university = tx.input("university");
        if (university == null || ZERO_ADDRESS.equals(university))
                                                return Receipt.revert(tx.getTxId(), "zero address");
        TxWorkSimulator.work(university, TxWorkSimulator.ADD_ISSUER);
        s.put(isIssuerKey(university), Boolean.TRUE);                              // W isIssuer[u]
        return Receipt.success(tx.getTxId(), "IssuerAdded(" + university + ")");
    }

    // ------------------------------------------------------------------ //
    //  commitCredential — onlyIssuer                                      //
    // ------------------------------------------------------------------ //

    static Receipt commitCredential(Transaction tx, StateView s) {
        if (!Boolean.TRUE.equals(s.get(isIssuerKey(tx.getSender()))))              // R isIssuer[msg.sender]
                                                return Receipt.revert(tx.getTxId(), "onlyIssuer");
        String c = tx.input("commitment");
        if (c == null || c.isEmpty() || c.equals("0"))
                                                return Receipt.revert(tx.getTxId(), "empty commitment");
        if (s.get(issuerOfKey(c)) != null)      return Receipt.revert(tx.getTxId(), "commitment exists"); // R issuerOf[c]
        TxWorkSimulator.work(c, TxWorkSimulator.COMMIT);
        s.put(issuerOfKey(c), tx.getSender());                                     // W issuerOf[c]
        return Receipt.success(tx.getTxId(), "CredentialCommitted(" + c + ")");
    }

    // ------------------------------------------------------------------ //
    //  verifyProof — anyone (the employer), proof bound to msg.sender     //
    // ------------------------------------------------------------------ //

    static Receipt verifyProof(Transaction tx, StateView s) {
        String c = tx.input("commitment"), threshold = tx.input("threshold");
        String nonce = tx.input("nonce"), expiry = tx.input("expiry");
        if (blockTimestamp > Long.parseLong(expiry))
                                                return Receipt.revert(tx.getTxId(), "proof expired");
        if (s.get(issuerOfKey(c)) == null)      return Receipt.revert(tx.getTxId(), "unknown commitment");   // R issuerOf[c]
        if (Boolean.TRUE.equals(s.get(revokedKey(c))))
                                                return Receipt.revert(tx.getTxId(), "credential revoked");   // R revoked[c]
        if (s.get(usedNonceKey(nonce)) != null) return Receipt.revert(tx.getTxId(), "nonce used (replay)");  // R usedNonces[n]
        TxWorkSimulator.work(tx.input("proof"), TxWorkSimulator.VERIFY);          // Groth16 pairing check
        if (!expectedProof(c, threshold, nonce, tx.getSender(), expiry).equals(tx.input("proof")))
                                                return Receipt.revert(tx.getTxId(), "invalid proof");
        s.put(usedNonceKey(nonce), Boolean.TRUE);                                  // W usedNonces[n]
        return Receipt.success(tx.getTxId(), "ProofVerified(" + c + ", " + threshold + ")");
    }

    // ------------------------------------------------------------------ //
    //  revokeCredential — only the original issuer                       //
    // ------------------------------------------------------------------ //

    static Receipt revokeCredential(Transaction tx, StateView s) {
        String c = tx.input("commitment");
        Object issuer = s.get(issuerOfKey(c));                                     // R issuerOf[c]
        if (issuer == null)                     return Receipt.revert(tx.getTxId(), "unknown commitment");
        if (!issuer.equals(tx.getSender()))     return Receipt.revert(tx.getTxId(), "only original issuer");
        if (Boolean.TRUE.equals(s.get(revokedKey(c))))
                                                return Receipt.revert(tx.getTxId(), "already revoked");      // R revoked[c]
        TxWorkSimulator.work(c, TxWorkSimulator.REVOKE);
        s.put(revokedKey(c), Boolean.TRUE);                                        // W revoked[c]
        return Receipt.success(tx.getTxId(), "CredentialRevoked(" + c + ")");
    }
}
