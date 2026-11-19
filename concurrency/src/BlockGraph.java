import java.util.*;

/**
 * BlockGraph (BG) — the conflict graph the concurrent miner publishes with
 * the block (Anjana et al., PDP 2019).
 *
 *  - one vertex per transaction
 *  - an edge Ti -> Tj when Ti and Tj access a common key, at least one of
 *    them writes it, and Ti committed before Tj (WR, RW and WW dependencies)
 *
 * The graph is built incrementally inside the miner's commit section, so the
 * edge direction always follows the order in which the miner's optimistic
 * execution serialised the transactions. Validators execute the block by
 * following the BG: transactions with no pending predecessors run in
 * parallel, and dependent transactions wait. This is deterministic and
 * reproduces exactly the miner's final state.
 */
public class BlockGraph {

    private final int                n;
    private final List<Set<Integer>> successors;
    private final int[]              inDegree;
    private final List<Integer>      commitOrder = new ArrayList<>();
    private final boolean[]          hasConflict;

    // per-key bookkeeping while building
    private final Map<String, Integer>       lastWriter    = new HashMap<>();
    private final Map<String, List<Integer>> readersSince  = new HashMap<>();
    private int edgeCount = 0;

    public BlockGraph(int n) {
        this.n = n;
        this.successors = new ArrayList<>(n);
        for (int i = 0; i < n; i++) successors.add(new LinkedHashSet<>());
        this.inDegree    = new int[n];
        this.hasConflict = new boolean[n];
    }

    /**
     * Called (under the miner's commit lock) when transaction {@code tx}
     * commits with the given read and write sets.
     */
    public void onCommit(int tx, Set<String> reads, Set<String> writes) {
        commitOrder.add(tx);
        for (String key : reads) {
            Integer w = lastWriter.get(key);
            if (w != null && w != tx) addEdge(w, tx);                         // write -> read
            readersSince.computeIfAbsent(key, k -> new ArrayList<>()).add(tx);
        }
        for (String key : writes) {
            Integer w = lastWriter.get(key);
            if (w != null && w != tx) addEdge(w, tx);                         // write -> write
            List<Integer> rs = readersSince.get(key);
            if (rs != null) for (int r : rs) if (r != tx) addEdge(r, tx);     // read -> write
            readersSince.put(key, new ArrayList<>());
            lastWriter.put(key, tx);
        }
    }

    private void addEdge(int from, int to) {
        if (successors.get(from).add(to)) {
            inDegree[to]++;
            edgeCount++;
            hasConflict[from] = true;
            hasConflict[to]   = true;
        }
    }

    public int               size()          { return n; }
    public Set<Integer>      successors(int i){ return successors.get(i); }
    public int[]             inDegreeCopy()  { return inDegree.clone(); }
    public List<Integer>     commitOrder()   { return commitOrder; }
    public int               edgeCount()     { return edgeCount; }

    /** Measured conflict %: transactions with at least one dependency edge. */
    public double conflictPercent() {
        int c = 0;
        for (boolean b : hasConflict) if (b) c++;
        return 100.0 * c / n;
    }

    /** Longest dependency chain — a lower bound on parallel steps. */
    public int criticalPathLength() {
        int[] depth = new int[n];
        int best = 0;
        for (int v : commitOrder) {                    // commit order is a topological order
            depth[v] = Math.max(depth[v], 1);
            best = Math.max(best, depth[v]);
            for (int s : successors.get(v)) depth[s] = Math.max(depth[s], depth[v] + 1);
        }
        return best;
    }
}
