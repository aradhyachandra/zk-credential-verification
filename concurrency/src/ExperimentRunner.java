import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ExperimentRunner — Component 4: sequential vs concurrent execution.
 *
 * For one configuration (transactions per block N, threads T, conflict %)
 * it generates one block and then, for every repetition, starting from a
 * fresh copy of the genesis state each time:
 *
 *   1. Serial miner        — SequentialExecutor, block order
 *   2. Concurrent miner    — ConcurrentExecutor (optimistic STM, T threads),
 *                            produces the Block Graph and final state root
 *   3. Serial validator    — SequentialExecutor on the miner's published order
 *   4. Concurrent validator— ConcurrentValidator following the BG (T threads)
 *
 * Both validators must reproduce the miner's state root (checked every run).
 * Methodology follows Anjana et al.: warm-up runs are discarded (JIT), then
 * the MEDIAN of RUNS repetitions is reported (with the inter-quartile range),
 * so one or two runs disturbed by other programs on the laptop cannot shift a
 * point. Throughput = N / median time, speedup = median serial time / median
 * concurrent time, so all reported numbers are mutually consistent.
 */
public class ExperimentRunner {

    public static final String CSV_HEADER =
        "experiment,param,txCount,threads,conflictTargetPct,conflictMeasuredPct,"
      + "serialMinerMs,serialMinerIqr,concMinerMs,concMinerIqr,"
      + "serialValidatorMs,serialValidatorIqr,concValidatorMs,concValidatorIqr,"
      + "serialTput,concMinerTput,concValidatorTput,minerSpeedup,validatorSpeedup,"
      + "avgAborts,bgEdges,criticalPath,reverted,validRuns,runs";

    private final int runs;
    private final int warmups;

    public ExperimentRunner(int runs, int warmups) {
        this.runs    = runs;
        this.warmups = warmups;
    }

    /** Aggregated result of one configuration. */
    public static class Row {
        String experiment; int param, n, threads, conflictTarget;
        double conflictMeasured;
        double sMiner, sMinerSd, cMiner, cMinerSd, sVal, sValSd, cVal, cValSd, aborts;
        int edges, critPath, reverted, validRuns, runs;

        double serialTput()   { return n / (sMiner / 1000.0); }
        double concTput()     { return n / (cMiner / 1000.0); }
        double concValTput()  { return n / (cVal   / 1000.0); }
        double minerSpeedup() { return sMiner / cMiner; }
        double valSpeedup()   { return sVal / cVal; }

        String csv() {
            return String.format("%s,%d,%d,%d,%d,%.1f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.0f,%.0f,%.0f,%.3f,%.3f,%.2f,%d,%d,%d,%d,%d",
                experiment, param, n, threads, conflictTarget, conflictMeasured,
                sMiner, sMinerSd, cMiner, cMinerSd, sVal, sValSd, cVal, cValSd,
                serialTput(), concTput(), concValTput(), minerSpeedup(), valSpeedup(),
                aborts, edges, critPath, reverted, validRuns, runs);
        }

        String pretty() {
            return String.format("  %6d | %4d | %3d | %5.1f%% | %8.2f | %8.2f | %8.2f | %8.2f | %5.2fx | %5.2fx | %7.2f | %8.0f | %8.0f | %d/%d",
                param, n, threads, conflictMeasured, sMiner, cMiner, sVal, cVal,
                minerSpeedup(), valSpeedup(), aborts, serialTput(), concTput(), validRuns, runs);
        }
    }

    public static String prettyHeader(String paramName) {
        return String.format("  %6s | %4s | %3s | %6s | %8s | %8s | %8s | %8s | %6s | %6s | %7s | %8s | %8s | %s%n",
                paramName, "N", "T", "confl", "serMinMs", "conMinMs", "serValMs", "conValMs",
                "minSpd", "valSpd", "aborts", "serTPS", "conTPS", "valid")
             + "  " + "-".repeat(132);
    }

    public Row run(String experiment, int param, int n, int threads, int conflictPct, long seed) {
        TransactionGenerator gen = new TransactionGenerator(seed);
        List<Transaction> block = gen.generate(n, conflictPct);
        SharedState genesis = TransactionGenerator.genesisState();

        SequentialExecutor  seq  = new SequentialExecutor();
        ConcurrentExecutor  conc = new ConcurrentExecutor();
        ConcurrentValidator cval = new ConcurrentValidator();

        double[] sm = new double[runs], cm = new double[runs], sv = new double[runs], cv = new double[runs];
        long abortSum = 0;
        int valid = 0;
        Row row = new Row();

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int r = -warmups; r < runs; r++) {
                Result serialMiner = seq.execute(block, genesis.copy());

                ConcurrentExecutor.MinedBlock mined = conc.execute(block, genesis.copy(), pool);

                Result serialVal = seq.execute(mined.serialOrder, genesis.copy());
                Result concVal   = cval.execute(block, mined.blockGraph, genesis.copy(), pool);

                String minerRoot = mined.result.getStateRoot();
                boolean ok = minerRoot.equals(serialVal.getStateRoot())
                          && minerRoot.equals(concVal.getStateRoot());

                if (r >= 0) {
                    sm[r] = serialMiner.getTotalTimeMs();
                    cm[r] = mined.result.getTotalTimeMs();
                    sv[r] = serialVal.getTotalTimeMs();
                    cv[r] = concVal.getTotalTimeMs();
                    abortSum += mined.result.getAbortCount();
                    if (ok) valid++;
                    if (r == runs - 1) {
                        row.conflictMeasured = mined.blockGraph.conflictPercent();
                        row.edges    = mined.blockGraph.edgeCount();
                        row.critPath = mined.blockGraph.criticalPathLength();
                        row.reverted = mined.result.revertedCount();
                    }
                }
            }
        } finally {
            pool.shutdown();
        }

        row.experiment = experiment; row.param = param; row.n = n; row.threads = threads;
        row.conflictTarget = conflictPct;
        row.sMiner = median(sm); row.sMinerSd = iqr(sm);
        row.cMiner = median(cm); row.cMinerSd = iqr(cm);
        row.sVal   = median(sv); row.sValSd   = iqr(sv);
        row.cVal   = median(cv); row.cValSd   = iqr(cv);
        row.aborts = (double) abortSum / runs;
        row.validRuns = valid; row.runs = runs;
        return row;
    }

    /** Median of the measured runs. */
    static double median(double[] a) {
        return quantile(a, 0.5);
    }

    /** Inter-quartile range (Q3 - Q1): spread of the middle half of the runs. */
    static double iqr(double[] a) {
        return quantile(a, 0.75) - quantile(a, 0.25);
    }

    static double quantile(double[] a, double q) {
        double[] s = a.clone();
        java.util.Arrays.sort(s);
        double pos = q * (s.length - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        return s[lo] + (s[hi] - s[lo]) * (pos - lo);
    }

    static double mean(double[] a) {
        double s = 0; for (double x : a) s += x; return s / a.length;
    }

    static double sd(double[] a) {
        if (a.length < 2) return 0;
        double m = mean(a), s = 0;
        for (double x : a) s += (x - m) * (x - m);
        return Math.sqrt(s / (a.length - 1));
    }

    public static PrintWriter csv(String path) throws IOException {
        PrintWriter w = new PrintWriter(new FileWriter(path));
        w.println(CSV_HEADER);
        return w;
    }
}
