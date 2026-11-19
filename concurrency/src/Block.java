import java.util.ArrayList;
import java.util.List;

/**
 * Block — one block of the simulated blockchain.
 *
 * Header fields (all covered by the block hash):
 *   index, timestamp, previousHash, merkleRoot (of the tx hashes),
 *   stateRoot (world state after executing the block), difficulty prefix, nonce
 *
 * The body holds at most {@value #MAX_TX_PER_BLOCK} transactions.
 */
public class Block {

    public static final int MAX_TX_PER_BLOCK = 150;

    private final int               index;
    private final long              timestamp;
    private final String            previousHash;
    private final List<Transaction> transactions;
    private final String            merkleRoot;
    private final String            stateRoot;
    private final String            difficultyPrefix;

    /** Set by the miner */
    private long   nonce;
    private String hash = "";
    private double miningTimeMs;
    private double executionTimeMs;

    public Block(int index, List<Transaction> transactions, String previousHash,
                 String stateRoot, String difficultyPrefix) {
        if (transactions.size() > MAX_TX_PER_BLOCK) {
            throw new IllegalArgumentException("block exceeds " + MAX_TX_PER_BLOCK + " transactions");
        }
        this.index            = index;
        this.timestamp        = System.currentTimeMillis();
        this.previousHash     = previousHash;
        this.transactions     = new ArrayList<>(transactions);
        this.merkleRoot       = computeMerkleRoot(this.transactions);
        this.stateRoot        = stateRoot;
        this.difficultyPrefix = difficultyPrefix;
    }

    // ------------------------------------------------------------------ //
    //  Hashing                                                            //
    // ------------------------------------------------------------------ //

    /** Block header serialised for hashing. */
    public String header() {
        return index + "|" + timestamp + "|" + previousHash + "|" + merkleRoot + "|"
             + stateRoot + "|" + difficultyPrefix + "|" + nonce;
    }

    /** SHA-256 of the block header. */
    public String computeHash() {
        return Crypto.sha256Hex(header());
    }

    /**
     * Binary Merkle tree over the transaction hashes; an odd node is paired
     * with itself (as in Bitcoin). Changing any transaction changes the root
     * and therefore the block hash.
     */
    public static String computeMerkleRoot(List<Transaction> txs) {
        if (txs.isEmpty()) return Crypto.sha256Hex("");
        List<String> level = new ArrayList<>();
        for (Transaction tx : txs) level.add(tx.txHash());
        while (level.size() > 1) {
            List<String> next = new ArrayList<>();
            for (int i = 0; i < level.size(); i += 2) {
                String left  = level.get(i);
                String right = (i + 1 < level.size()) ? level.get(i + 1) : left;
                next.add(Crypto.sha256Hex(left + right));
            }
            level = next;
        }
        return level.get(0);
    }

    // ------------------------------------------------------------------ //
    //  Getters / Setters                                                  //
    // ------------------------------------------------------------------ //

    public int               getIndex()            { return index;            }
    public long              getTimestamp()        { return timestamp;        }
    public String            getPreviousHash()     { return previousHash;     }
    public List<Transaction> getTransactions()     { return transactions;     }
    public String            getMerkleRoot()       { return merkleRoot;       }
    public String            getStateRoot()        { return stateRoot;        }
    public String            getDifficultyPrefix() { return difficultyPrefix; }
    public long              getNonce()            { return nonce;            }
    public String            getHash()             { return hash;             }
    public double            getMiningTimeMs()     { return miningTimeMs;     }
    public double            getExecutionTimeMs()  { return executionTimeMs;  }

    public void setNonce(long nonce)              { this.nonce = nonce; }
    public void setHash(String hash)              { this.hash  = hash;  }
    public void setMiningTimeMs(double ms)        { this.miningTimeMs = ms; }
    public void setExecutionTimeMs(double ms)     { this.executionTimeMs = ms; }
}
