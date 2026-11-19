import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * RegistryTest — correctness checks run before the experiments.
 *
 *  1. Contract cases: the same cases as scripts/e2e_test.js / e2e_sepolia.js against the Java model,
 *     expecting the same outcome and the same revert message as the Solidity contract.
 *  2. Serial equivalence: for many blocks (sizes, conflict %, thread counts, seeds) the concurrent miner,
 *     the serial validator (miner's commit order) and the Block-Graph validator must all reach the same
 *     state root and the same receipts; the measured conflict % is printed next to the target.
 *
 * Usage (from concurrency/):  java -cp out RegistryTest      (exit code 1 on any failure)
 */
public class RegistryTest {

    static int pass = 0, fail = 0;

    static void check(String name, Receipt r, String expect) {
        String got = r.isSuccess() ? "SUCCESS" : r.getMessage();
        boolean ok = got.equals(expect);
        if (ok) pass++; else fail++;
        System.out.printf("  %s %-58s %s%n", ok ? "ok " : "!! ", name, ok ? got : "expected " + expect + ", got " + got);
    }

    static Transaction tx(String sender, String fn, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new Transaction("T", sender, fn, m, false, "test");
    }

    static Transaction verify(String sender, String c, String thr, String nonce, long expiry, String proof) {
        return tx(sender, "verifyProof", "commitment", c, "threshold", thr, "nonce", nonce,
                  "expiry", Long.toString(expiry), "proof", proof);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("1. Contract cases (Java model vs CredentialRegistry.sol)");
        SharedState s = new SharedState();
        String A = CredentialRegistry.ADMIN, U = "0xUNIV", U2 = "0xUNIV2", EMP = "0xEMPLOYER", EVE = "0xEVE";
        long now = CredentialRegistry.blockTimestamp, exp = now + 3600;
        String C = CredentialRegistry.commitmentOf("10001", "1", "842", "salt");
        String CLOW = CredentialRegistry.commitmentOf("10002", "1", "750", "salt2");
        java.util.function.Function<Transaction, Receipt> run = (t) -> CredentialRegistry.execute(t, s);

        check("admin.addIssuer(univ)",                       run.apply(tx(A, "addIssuer", "university", U)), "SUCCESS");
        check("eve.addIssuer(eve)                 [non-admin]", run.apply(tx(EVE, "addIssuer", "university", EVE)), "onlyAdmin");
        check("admin.addIssuer(0x0)               [zero address]", run.apply(tx(A, "addIssuer", "university", CredentialRegistry.ZERO_ADDRESS)), "zero address");
        check("univ.commitCredential(C)",                    run.apply(tx(U, "commitCredential", "commitment", C)), "SUCCESS");
        check("univ.commitCredential(C)           [duplicate]", run.apply(tx(U, "commitCredential", "commitment", C)), "commitment exists");
        check("eve.commitCredential(X)            [not an issuer]", run.apply(tx(EVE, "commitCredential", "commitment", "12345")), "onlyIssuer");
        check("univ.commitCredential(0)           [empty]", run.apply(tx(U, "commitCredential", "commitment", "0")), "empty commitment");
        check("univ.commitCredential(C_low)",                run.apply(tx(U, "commitCredential", "commitment", CLOW)), "SUCCESS");

        String p1 = CredentialRegistry.expectedProof(C, "800", "n1", EMP, Long.toString(exp));
        check("employer.verifyProof(C, 8.00, n1)  [honest]", run.apply(verify(EMP, C, "800", "n1", exp, p1)), "SUCCESS");
        check("employer.verifyProof(C, 8.00, n1)  [replayed]", run.apply(verify(EMP, C, "800", "n1", exp, p1)), "nonce used (replay)");
        String p2 = CredentialRegistry.expectedProof(C, "800", "n2", EMP, Long.toString(exp));
        check("eve.verifyProof(C, 8.00, n2)       [front-run: copied]", run.apply(verify(EVE, C, "800", "n2", exp, p2)), "invalid proof");
        check("employer.verifyProof(C, 8.00, n2)  [after front-run]", run.apply(verify(EMP, C, "800", "n2", exp, p2)), "SUCCESS");
        String p3 = CredentialRegistry.expectedProof(C, "700", "n3", EMP, Long.toString(exp));
        check("employer.verifyProof(C, 8.00, n3)  [proof for 7.00]", run.apply(verify(EMP, C, "800", "n3", exp, p3)), "invalid proof");
        check("employer.verifyProof(C, 8.00, n4)  [tampered]", run.apply(verify(EMP, C, "800", "n4", exp, "deadbeef")), "invalid proof");
        long past = now - 10;
        String p5 = CredentialRegistry.expectedProof(C, "800", "n5", EMP, Long.toString(past));
        check("employer.verifyProof(C, 8.00, n5)  [expired]", run.apply(verify(EMP, C, "800", "n5", past, p5)), "proof expired");
        check("employer.verifyProof(X, ...)       [unknown commitment]", run.apply(verify(EMP, "999", "800", "n7", exp, "x")), "unknown commitment");

        check("admin.addIssuer(univ2)",                      run.apply(tx(A, "addIssuer", "university", U2)), "SUCCESS");
        check("univ2.revokeCredential(C)          [not original issuer]", run.apply(tx(U2, "revokeCredential", "commitment", C)), "only original issuer");
        check("univ.revokeCredential(C)",                    run.apply(tx(U, "revokeCredential", "commitment", C)), "SUCCESS");
        check("univ.revokeCredential(C)           [again]", run.apply(tx(U, "revokeCredential", "commitment", C)), "already revoked");
        String p6 = CredentialRegistry.expectedProof(C, "800", "n6", EMP, Long.toString(exp));
        check("employer.verifyProof(C, 8.00, n6)  [after revocation]", run.apply(verify(EMP, C, "800", "n6", exp, p6)), "credential revoked");

        System.out.println();
        System.out.println("2. Serial equivalence: concurrent miner == serial validator == Block-Graph validator");
        System.out.println("     N | conf% | thr | seeds | measured conf% (min-max) | aborts (max) | roots+receipts equal");
        SharedState genesis = TransactionGenerator.genesisState();
        SequentialExecutor seq = new SequentialExecutor();
        ConcurrentExecutor conc = new ConcurrentExecutor();
        ConcurrentValidator cval = new ConcurrentValidator();
        for (int n : new int[]{50, 100, 300, 500}) {
            for (int cf : new int[]{10, 25, 50, 90}) {
                for (int t : new int[]{2, 8, 16}) {
                    ExecutorService pool = Executors.newFixedThreadPool(t);
                    double mn = 101, mx = -1; int maxAborts = 0; boolean allOk = true;
                    int seeds = 5;
                    for (long seed = 1; seed <= seeds; seed++) {
                        List<Transaction> block = new TransactionGenerator(seed * 7919 + n + cf).generate(n, cf);
                        ConcurrentExecutor.MinedBlock mined = conc.execute(block, genesis.copy(), pool);
                        Result sv = seq.execute(mined.serialOrder, genesis.copy());
                        Result cv = cval.execute(block, mined.blockGraph, genesis.copy(), pool);
                        String root = mined.result.getStateRoot();
                        boolean ok = root.equals(sv.getStateRoot()) && root.equals(cv.getStateRoot());
                        // receipts: BG validator indexes like the block; serial validator follows commit order
                        for (int i = 0; i < n && ok; i++) {
                            Receipt m = mined.result.getReceipts().get(i), v = cv.getReceipts().get(i);
                            ok = m.getStatus() == v.getStatus() && Objects.equals(m.getMessage(), v.getMessage());
                        }
                        List<Integer> order = mined.blockGraph.commitOrder();
                        for (int i = 0; i < n && ok; i++) {
                            ok = mined.result.getReceipts().get(order.get(i)).getStatus() == sv.getReceipts().get(i).getStatus();
                        }
                        allOk &= ok;
                        double m = mined.blockGraph.conflictPercent();
                        mn = Math.min(mn, m); mx = Math.max(mx, m);
                        maxAborts = Math.max(maxAborts, mined.result.getAbortCount());
                    }
                    pool.shutdown();
                    if (allOk) pass++; else fail++;
                    System.out.printf("  %4d | %5d | %3d | %5d | %10.1f - %-10.1f | %12d | %s%n", n, cf, t, seeds, mn, mx, maxAborts, allOk ? "yes" : "NO !!");
                }
            }
        }
        System.out.println();
        System.out.printf("RESULT: %d passed, %d failed%n", pass, fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
