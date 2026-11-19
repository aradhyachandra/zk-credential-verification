import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Main — entry point.
 *
 *   Component 3 : 400 transactions -> genesis + 3 PoW blocks (prefix "64")
 *   Component 4 : sequential vs concurrent execution experiments
 *       B. vary threads       1, 2, 4, 8, 16   (N = 100, conflict = 25%)
 *          -> picks the better of 8 / 16 threads for A and C
 *       A. vary N             50, 100, 300, 400, 500   (conflict = 25%)
 *       C. vary conflict %    10, 25, 50, 90           (N = 100)
 *
 * Blocks contain CredentialRegistry transactions (addIssuer, commitCredential, verifyProof,
 * revokeCredential) with the same checks as contracts/CredentialRegistry.sol.
 *
 * Usage (from concurrency/):  java -cp out Main full   [outDir]   (15 measured runs + 3 warm-ups)
 *                             java -cp out Main quick  [outDir]   (fast smoke test)
 */
public class Main {

    public static void main(String[] args) throws IOException {
        boolean quick = args.length > 0 && args[0].equals("quick");
        int runs    = quick ? 2 : 15;
        int warmups = quick ? 1 : 3;
        String out  = args.length > 1 ? args[1] : "../results/concurrency";
        new File(out).mkdirs();

        banner("CSD436 Group 10 - CredentialRegistry transactions: sequential vs concurrent execution");
        System.out.printf("  Java %s | %s %s | %d logical CPU cores%n",
                System.getProperty("java.version"), System.getProperty("os.name"),
                System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors());
        System.out.printf("  Experiments: median of %d measured runs after %d warm-up runs (+ one JVM-wide warm-up pass)%n%n", runs, warmups);

        if (args.length > 0 && args[0].equals("baseline1t")) { baseline1Thread(out, runs, warmups); return; }

        // ============================================================== //
        //  Component 3 — transactions + PoW blocks                        //
        // ============================================================== //
        section("COMPONENT 3: Transaction generation + sequential execution + PoW block creation");
        new Blockchain().run(out);

        ExperimentRunner runner = new ExperimentRunner(runs, warmups);

        // JVM-wide warm-up: one discarded pass (N = 100, 25 % conflict, every thread
        // count) so that the first measured configuration is not penalised by JIT compilation.
        ExperimentRunner warm = new ExperimentRunner(quick ? 1 : 3, 1);
        for (int t : new int[]{1, 2, 4, 8, 16}) warm.run("warmup", t, 100, t, 25, 999L);

        // ============================================================== //
        //  Experiment B — vary threads (N=100, conflict=25%)              //
        // ============================================================== //
        section("EXPERIMENT B: Vary threads  (N = 100 tx/block, conflict = 25%; 1 thread = sequential baseline)");
        System.out.println(ExperimentRunner.prettyHeader("thr"));
        List<ExperimentRunner.Row> rowsB = new ArrayList<>();
        try (PrintWriter w = ExperimentRunner.csv(out + "/experiment_B.csv")) {
            for (int t : new int[]{1, 2, 4, 8, 16}) {
                ExperimentRunner.Row r = runner.run("B_threads", t, 100, t, 25, 1000L);
                rowsB.add(r); w.println(r.csv()); System.out.println(r.pretty());
            }
        }
        double t8 = rowsB.get(3).cMiner, t16 = rowsB.get(4).cMiner;
        int bestThreads = (t16 < t8) ? 16 : 8;
        System.out.printf("%n  -> concurrent miner time: 8 threads = %.2f ms, 16 threads = %.2f ms  =>  using %d threads for A and C%n%n",
                          t8, t16, bestThreads);

        // ============================================================== //
        //  Experiment A — vary transactions per block                     //
        // ============================================================== //
        section("EXPERIMENT A: Vary transactions per block  (conflict = 25%, threads = " + bestThreads + ")");
        System.out.println(ExperimentRunner.prettyHeader("N"));
        try (PrintWriter w = ExperimentRunner.csv(out + "/experiment_A.csv")) {
            for (int n : new int[]{50, 100, 300, 400, 500}) {
                ExperimentRunner.Row r = runner.run("A_txCount", n, n, bestThreads, 25, 2000L + n);
                w.println(r.csv()); System.out.println(r.pretty());
            }
        }
        System.out.println();

        // ============================================================== //
        //  Experiment C — vary conflict %                                 //
        // ============================================================== //
        section("EXPERIMENT C: Vary conflict %  (N = 100 tx/block, threads = " + bestThreads + ")");
        System.out.println(ExperimentRunner.prettyHeader("conf%"));
        try (PrintWriter w = ExperimentRunner.csv(out + "/experiment_C.csv")) {
            for (int c : new int[]{10, 25, 50, 90}) {
                ExperimentRunner.Row r = runner.run("C_conflict", c, 100, bestThreads, c, 3000L);
                w.println(r.csv()); System.out.println(r.pretty());
            }
        }
        System.out.println();
        System.out.println("  [CSV] Wrote " + out + "/experiment_A.csv, experiment_B.csv, experiment_C.csv");
        banner("All experiments complete.");
    }

    /**
     * 1-thread concurrent baseline for experiments A and C: the same blocks (same seeds) run with a 1-thread
     * pool, so speedups can also be reported against the concurrent executor on one thread.
     * Usage: java -cp out Main baseline1t [outDir]
     */
    private static void baseline1Thread(String out, int runs, int warmups) throws IOException {
        ExperimentRunner runner = new ExperimentRunner(runs, warmups);
        new ExperimentRunner(3, 1).run("warmup", 1, 100, 1, 25, 999L);
        section("BASELINE A: 1-thread concurrent executor, same blocks as experiment A");
        System.out.println(ExperimentRunner.prettyHeader("N"));
        try (PrintWriter w = ExperimentRunner.csv(out + "/experiment_A_1thread.csv")) {
            for (int n : new int[]{50, 100, 300, 400, 500}) {
                ExperimentRunner.Row r = runner.run("A_txCount_1thread", n, n, 1, 25, 2000L + n);
                w.println(r.csv()); System.out.println(r.pretty());
            }
        }
        section("BASELINE C: 1-thread concurrent executor, same blocks as experiment C");
        System.out.println(ExperimentRunner.prettyHeader("conf%"));
        try (PrintWriter w = ExperimentRunner.csv(out + "/experiment_C_1thread.csv")) {
            for (int c : new int[]{10, 25, 50, 90}) {
                ExperimentRunner.Row r = runner.run("C_conflict_1thread", c, 100, 1, c, 3000L);
                w.println(r.csv()); System.out.println(r.pretty());
            }
        }
    }

    private static void banner(String s) {
        System.out.println("=".repeat(100));
        System.out.println("  " + s);
        System.out.println("=".repeat(100));
    }

    private static void section(String s) {
        System.out.println("-".repeat(100));
        System.out.println("  " + s);
        System.out.println("-".repeat(100));
    }
}
