import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ConcurrentExecutor — the concurrent MINER, using optimistic Software
 * Transactional Memory (STM) in the style of Anjana et al. (PDP 2019).
 *
 * Every transaction of the block is submitted to a fixed thread pool:
 *   1. Execute  : run the contract inside a private TxContext — reads record
 *                 the version seen, writes are buffered (no locks held).
 *   2. Validate : enter a short commit section and check that no key in the
 *                 read-set has been overwritten since it was read.
 *   3. Commit   : if valid, publish the writes and add the transaction to
 *                 the Block Graph (BG) with edges from every earlier
 *                 conflicting transaction.
 *      Abort    : otherwise discard everything and re-execute (counted as an
 *                 abort). Re-execution repeats the full contract work, which
 *                 is the real price of a conflict.
 *
 * The committed schedule is conflict-serialisable: it equals a serial run in
 * commit order. The miner publishes the block together with its BG and final
 * state root, so validators can re-execute it concurrently and deterministically.
 *
 * (Simplification vs. the paper: validation is done once at commit time with
 * per-key versions rather than with BTO timestamps on every access; the
 * contract work — the expensive part — still runs fully in parallel.)
 */
public class ConcurrentExecutor {

    /** Result of concurrent mining: timing + BG + equivalent serial order. */
    public static class MinedBlock {
        public final Result            result;
        public final BlockGraph        blockGraph;
        public final List<Transaction> serialOrder;   // transactions in commit order

        MinedBlock(Result result, BlockGraph bg, List<Transaction> serialOrder) {
            this.result      = result;
            this.blockGraph  = bg;
            this.serialOrder = serialOrder;
        }
    }

    private final Object commitLock = new Object();

    public MinedBlock execute(List<Transaction> transactions,
                              SharedState state,
                              ExecutorService pool) {

        int n = transactions.size();
        Receipt[]      receipts     = new Receipt[n];
        BlockGraph     bg           = new BlockGraph(n);
        AtomicInteger  abortCounter = new AtomicInteger(0);
        CountDownLatch latch        = new CountDownLatch(n);

        long start = System.nanoTime();

        for (int i = 0; i < n; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    receipts[idx] = executeWithRetry(idx, transactions.get(idx), state, bg, abortCounter);
                } finally {
                    latch.countDown();
                }
            });
        }

        // Wait for every transaction to commit
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while waiting for txns", e);
        }

        long elapsed = System.nanoTime() - start;

        List<Transaction> order = new ArrayList<>(n);
        for (int i : bg.commitOrder()) order.add(transactions.get(i));

        Result r = new Result(elapsed, n, abortCounter.get(),
                              Arrays.asList(receipts), state.stateRoot());
        return new MinedBlock(r, bg, order);
    }

    /** Optimistic execute -> validate -> commit loop for one transaction. */
    private Receipt executeWithRetry(int idx, Transaction tx, SharedState state,
                                     BlockGraph bg, AtomicInteger abortCounter) {
        while (true) {
            // -------- Phase 1: execute speculatively (no locks) --------
            TxContext ctx = new TxContext(state);
            Receipt rc = CredentialRegistry.execute(tx, ctx);
            if (!rc.isSuccess()) ctx.discardWrites();     // reverted call writes nothing

            // -------- Phase 2+3: validate & commit (short critical section) --------
            synchronized (commitLock) {
                if (ctx.validate()) {
                    ctx.apply();
                    bg.onCommit(idx, ctx.readKeys(), ctx.writeKeys());
                    return rc;                            // committed successfully
                }
            }
            // Conflict detected — abort and retry
            abortCounter.incrementAndGet();
        }
    }
}
