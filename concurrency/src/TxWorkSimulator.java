import java.nio.charset.StandardCharsets;

/**
 * TxWorkSimulator — models the CPU cost of executing a contract call.
 *
 * The cost of each function is taken from the gas the REAL CredentialRegistry used on the local EVM
 * (results/e2e_test_output.txt, ganache):
 *
 *   addIssuer        45,150 gas      commitCredential  47,998 gas
 *   verifyProof     275,145 gas      revokeCredential  48,109 gas
 *
 * Every transaction pays the 21,000-gas intrinsic cost (signature recovery etc.); the rest of the function's
 * gas is charged when the call reaches its state update (for verifyProof: the pairing check), so a call that
 * reverts early is cheap, as on Ethereum. Work = chained SHA-256 rounds, 1 round per GAS_PER_ROUND gas;
 * GAS_PER_ROUND = 8 keeps the average cost per transaction close to the mid-sem calibration
 * (~0.5 ms per transaction on the Apple-silicon MacBook Air used for all runs).
 *
 * The same method is used by the sequential and the concurrent executors, so the comparison is fair.
 * Aborted transactions in the concurrent miner repeat this work — the real cost of a conflict.
 */
public final class TxWorkSimulator {

    static final int GAS_PER_ROUND = 8;

    static final int GAS_INTRINSIC  = 21_000;
    static final int GAS_ADD_ISSUER = 45_150;
    static final int GAS_COMMIT     = 47_998;
    static final int GAS_VERIFY     = 275_145;
    static final int GAS_REVOKE     = 48_109;

    // SHA-256 rounds per step
    static final int INTRINSIC  = GAS_INTRINSIC / GAS_PER_ROUND;
    static final int ADD_ISSUER = (GAS_ADD_ISSUER - GAS_INTRINSIC) / GAS_PER_ROUND;
    static final int COMMIT     = (GAS_COMMIT     - GAS_INTRINSIC) / GAS_PER_ROUND;
    static final int VERIFY     = (GAS_VERIFY     - GAS_INTRINSIC) / GAS_PER_ROUND;
    static final int REVOKE     = (GAS_REVOKE     - GAS_INTRINSIC) / GAS_PER_ROUND;

    private TxWorkSimulator() {}

    /** Burn {@code rounds} chained SHA-256 iterations; returns the digest so the JIT cannot drop the loop. */
    public static byte[] work(String seed, int rounds) {
        byte[] h = Crypto.sha256(seed.getBytes(StandardCharsets.UTF_8));
        for (int i = 1; i < rounds; i++) h = Crypto.sha256(h);
        return h;
    }
}
