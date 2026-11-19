/**
 * PoWMiner — Proof-of-Work using SHA-256.
 *
 * A block is valid only if SHA-256(header) starts with the last two digits
 * of my roll number 2410110064, i.e. the prefix "64". The miner increments
 * the nonce from 0 until the condition holds. With a 2-hex-digit prefix the
 * expected number of attempts is 16^2 = 256.
 */
public class PoWMiner {

    /** Required prefix: last 2 digits of roll number 2410110064. */
    public static final String REQUIRED_PREFIX = "64";

    /**
     * Mine the given block: increment nonce until the hash starts with the
     * required prefix. Sets nonce, hash and mining time on the block.
     *
     * @return number of hash attempts
     */
    public long mine(Block block) {
        long start = System.nanoTime();

        long nonce = 0;
        String hash;
        while (true) {
            block.setNonce(nonce);
            hash = block.computeHash();
            if (hash.startsWith(REQUIRED_PREFIX)) break;
            nonce++;
        }
        block.setHash(hash);                                   // winning nonce already set

        block.setMiningTimeMs((System.nanoTime() - start) / 1_000_000.0);
        return nonce + 1;
    }

    /** Full validity check used when verifying the chain. */
    public static boolean isValid(Block b, String expectedPrevHash) {
        return b.getHash().equals(b.computeHash())
            && b.getHash().startsWith(REQUIRED_PREFIX)
            && b.getPreviousHash().equals(expectedPrevHash)
            && b.getMerkleRoot().equals(Block.computeMerkleRoot(b.getTransactions()));
    }
}
