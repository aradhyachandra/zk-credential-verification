import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * SequentialExecutor — the baseline: executes the block's transactions one
 * after another on a single thread, in block order. This is how Ethereum
 * miners and validators execute smart contracts today.
 *
 * Used as: (1) the serial miner, (2) the serial validator (which re-executes
 * the block in the order the miner published), and (3) for Component 3,
 * where each block is executed sequentially before it is mined.
 */
public class SequentialExecutor {

    /** Timed sequential execution directly on the shared state. */
    public Result execute(List<Transaction> transactions, SharedState state) {
        List<Receipt> receipts = new ArrayList<>(transactions.size());
        long start = System.nanoTime();

        for (Transaction tx : transactions) {
            receipts.add(CredentialRegistry.execute(tx, state));
        }

        long elapsed = System.nanoTime() - start;
        return new Result(elapsed, transactions.size(), /* aborts= */ 0,
                          receipts, state.stateRoot());
    }

    /**
     * Sequential execution that also records which state keys each
     * transaction read and wrote (for the transaction-data export).
     * readKeys/writeKeys are filled in parallel with the receipts list.
     */
    public List<Receipt> executeRecording(List<Transaction> transactions, SharedState state,
                                          List<Set<String>> readKeys, List<Set<String>> writeKeys) {
        List<Receipt> receipts = new ArrayList<>(transactions.size());
        for (Transaction tx : transactions) {
            TxContext ctx = new TxContext(state);
            Receipt rc = CredentialRegistry.execute(tx, ctx);
            if (!rc.isSuccess()) ctx.discardWrites();
            ctx.apply();                                   // no concurrency: always valid
            receipts.add(rc);
            readKeys.add(ctx.readKeys());
            writeKeys.add(ctx.writeKeys());
        }
        return receipts;
    }
}
