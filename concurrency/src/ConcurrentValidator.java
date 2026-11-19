import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ConcurrentValidator — re-executes a mined block concurrently using the
 * Block Graph supplied by the miner (Anjana et al., PDP 2019).
 *
 * A transaction is dispatched to the thread pool as soon as all of its BG
 * predecessors have finished (in-degree reaches 0). Conflicting transactions
 * therefore run in the miner's order, independent ones run in parallel.
 * No STM, no aborts: the BG already removed all conflicts, so validation is
 * deterministic. The validator accepts the block only if its final state
 * root equals the one the miner published — this is what prevents a
 * malicious miner from publishing a wrong state (false block acceptance)
 * and an honest block from being rejected (false block rejection).
 */
public class ConcurrentValidator {

    public Result execute(List<Transaction> transactions,
                          BlockGraph bg,
                          SharedState state,
                          ExecutorService pool) {

        int n = transactions.size();
        Receipt[]       receipts = new Receipt[n];
        int[]           init     = bg.inDegreeCopy();
        AtomicInteger[] pending  = new AtomicInteger[n];
        for (int i = 0; i < n; i++) pending[i] = new AtomicInteger(init[i]);
        CountDownLatch  latch    = new CountDownLatch(n);

        long start = System.nanoTime();

        for (int i = 0; i < n; i++) {
            if (init[i] == 0) submit(i, transactions, bg, state, pool, receipts, pending, latch);
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }

        long elapsed = System.nanoTime() - start;
        return new Result(elapsed, n, 0, Arrays.asList(receipts), state.stateRoot());
    }

    private void submit(int i, List<Transaction> txs, BlockGraph bg, SharedState state,
                        ExecutorService pool, Receipt[] receipts,
                        AtomicInteger[] pending, CountDownLatch latch) {
        pool.submit(() -> {
            receipts[i] = CredentialRegistry.execute(txs.get(i), state);   // direct execution
            for (int s : bg.successors(i)) {
                if (pending[s].decrementAndGet() == 0) {
                    submit(s, txs, bg, state, pool, receipts, pending, latch);
                }
            }
            latch.countDown();
        });
    }
}
