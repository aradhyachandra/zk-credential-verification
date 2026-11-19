import java.util.List;

/**
 * Result — outcome of executing one block of transactions with one executor.
 */
public class Result {

    private final long          totalTimeNs;
    private final int           txCount;
    private final int           abortCount;
    private final List<Receipt> receipts;     // indexed like the input list
    private final String        stateRoot;    // final state after the block

    public Result(long totalTimeNs, int txCount, int abortCount,
                  List<Receipt> receipts, String stateRoot) {
        this.totalTimeNs = totalTimeNs;
        this.txCount     = txCount;
        this.abortCount  = abortCount;
        this.receipts    = receipts;
        this.stateRoot   = stateRoot;
    }

    public long          getTotalTimeNs() { return totalTimeNs; }
    public double        getTotalTimeMs() { return totalTimeNs / 1_000_000.0; }
    /** Transactions per second. */
    public double        getThroughput()  { return txCount / (totalTimeNs / 1_000_000_000.0); }
    public int           getAbortCount()  { return abortCount; }
    public List<Receipt> getReceipts()    { return receipts; }
    public String        getStateRoot()   { return stateRoot; }

    public int revertedCount() {
        int r = 0;
        for (Receipt rc : receipts) if (!rc.isSuccess()) r++;
        return r;
    }
}
