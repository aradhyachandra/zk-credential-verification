import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.*;

/**
 * Blockchain — Component 3: transaction generation, sequential execution
 * and Proof-of-Work block creation.
 *
 *  1. Generate 100 transactions for each of the 4 contract functions (400).
 *     4 per function are attacks (fake issuer, forged / replayed proof,
 *     revoking someone else's credential, non-admin addIssuer) that the
 *     contract must reject.
 *  2. Mine a genesis block (index 0, no transactions, prevHash = 64 zeros).
 *  3. Pack the transactions into blocks of at most 150, execute each block
 *     SEQUENTIALLY on the world state, record the state root, then mine the
 *     block with SHA-256 PoW (hash must start with "64").
 *  4. Verify the chain: hashes, links, Merkle roots, PoW, and re-execute all
 *     blocks from genesis to check every state root.
 *  5. Export transactions.csv and blocks.csv.
 */
public class Blockchain {

    private final List<Block> chain = new ArrayList<>();

    public void run(String outDir) throws IOException {
        TransactionGenerator gen = new TransactionGenerator(2410110064L);
        List<Transaction> txs = gen.generate(400, 0, 4);

        Map<String, Integer> perFn = new LinkedHashMap<>();
        for (String f : TransactionGenerator.FUNCTIONS) perFn.put(f, 0);
        for (Transaction t : txs) perFn.merge(t.getFunctionName(), 1, Integer::sum);

        System.out.printf("  Total transactions generated : %d%n", txs.size());
        System.out.printf("  Per function                 : %s%n", perFn);
        System.out.printf("  Block size limit             : %d transactions%n", Block.MAX_TX_PER_BLOCK);
        System.out.printf("  PoW condition                : SHA-256(header) starts with \"%s\" (roll no. 2410110064)%n%n",
                          PoWMiner.REQUIRED_PREFIX);

        System.out.println("  Sample transactions:");
        for (int i = 0; i < 8; i++) System.out.println("    " + txs.get(i));
        System.out.println();

        SharedState state = TransactionGenerator.genesisState();
        PoWMiner miner = new PoWMiner();
        SequentialExecutor seq = new SequentialExecutor();

        // ---------------- Genesis ----------------
        Block genesis = new Block(0, Collections.emptyList(), repeat('0', 64),
                                  state.stateRoot(), PoWMiner.REQUIRED_PREFIX);
        long genAttempts = miner.mine(genesis);
        chain.add(genesis);

        List<Long> attempts = new ArrayList<>();
        attempts.add(genAttempts);

        // ---------------- Data blocks ----------------
        List<Receipt>     allReceipts = new ArrayList<>();
        List<Set<String>> allReads    = new ArrayList<>();
        List<Set<String>> allWrites   = new ArrayList<>();
        List<Integer>     blockOf     = new ArrayList<>();

        for (int i = 0; i < txs.size(); i += Block.MAX_TX_PER_BLOCK) {
            List<Transaction> body = txs.subList(i, Math.min(i + Block.MAX_TX_PER_BLOCK, txs.size()));

            long t0 = System.nanoTime();
            List<Receipt> rcs = seq.executeRecording(body, state, allReads, allWrites);
            double execMs = (System.nanoTime() - t0) / 1_000_000.0;
            allReceipts.addAll(rcs);

            Block prev = chain.get(chain.size() - 1);
            Block b = new Block(chain.size(), body, prev.getHash(), state.stateRoot(), PoWMiner.REQUIRED_PREFIX);
            b.setExecutionTimeMs(execMs);
            attempts.add(miner.mine(b));
            chain.add(b);
            for (int k = 0; k < body.size(); k++) blockOf.add(b.getIndex());
        }

        // ---------------- Report ----------------
        System.out.println("  Block | Txns | OK  | Rev | Nonce | Attempts | Exec ms | Mine ms | Hash");
        System.out.println("  ------+------+-----+-----+-------+----------+---------+---------+-----------------------------------------------------------------");
        int offset = 0;
        for (int bi = 0; bi < chain.size(); bi++) {
            Block b = chain.get(bi);
            int ok = 0, rev = 0;
            for (int k = 0; k < b.getTransactions().size(); k++) {
                if (allReceipts.get(offset + k).isSuccess()) ok++; else rev++;
            }
            offset += b.getTransactions().size();
            System.out.printf("  %5d | %4d | %3d | %3d | %5d | %8d | %7.2f | %7.3f | %s%n",
                    b.getIndex(), b.getTransactions().size(), ok, rev, b.getNonce(), attempts.get(bi),
                    b.getExecutionTimeMs(), b.getMiningTimeMs(), b.getHash());
        }
        System.out.println();
        for (Block b : chain) {
            System.out.printf("  Block #%d  timestamp=%d%n", b.getIndex(), b.getTimestamp());
            System.out.printf("    prevHash   = %s%n", b.getPreviousHash());
            System.out.printf("    hash       = %s%n", b.getHash());
            System.out.printf("    merkleRoot = %s%n", b.getMerkleRoot());
            System.out.printf("    stateRoot  = %s%n", b.getStateRoot());
        }
        System.out.println();

        double totalMine = 0, totalExec = 0;
        for (Block b : chain) { totalMine += b.getMiningTimeMs(); totalExec += b.getExecutionTimeMs(); }
        System.out.printf("  Blocks: %d (1 genesis + %d data) | total mining %.3f ms | total sequential execution %.2f ms%n",
                          chain.size(), chain.size() - 1, totalMine, totalExec);

        // Receipts summary
        Map<String, int[]> summary = new LinkedHashMap<>();
        Map<String, Integer> reasons = new TreeMap<>();
        for (int k = 0; k < txs.size(); k++) {
            int[] c = summary.computeIfAbsent(txs.get(k).getFunctionName(), f -> new int[2]);
            if (allReceipts.get(k).isSuccess()) c[0]++; else {
                c[1]++;
                reasons.merge(allReceipts.get(k).getMessage(), 1, Integer::sum);
            }
        }
        System.out.println("  Execution outcome per function (SUCCESS / REVERTED):");
        for (Map.Entry<String, int[]> e : summary.entrySet()) {
            System.out.printf("    %-17s %3d / %d%n", e.getKey(), e.getValue()[0], e.getValue()[1]);
        }
        System.out.println("  Revert reasons:");
        for (Map.Entry<String, Integer> e : reasons.entrySet()) {
            System.out.printf("    %-48s x%d%n", e.getKey(), e.getValue());
        }
        System.out.println();

        // ---------------- Chain verification ----------------
        System.out.println("  Chain verification: " + (verifyChain() ? "VALID" : "INVALID")
                + " (hash recomputed, prefix \"64\", prev-hash links, Merkle roots, state roots by re-execution)");
        System.out.println();

        // ---------------- Export ----------------
        try (PrintWriter w = new PrintWriter(new FileWriter(outDir + "/transactions.csv"))) {
            w.println("block,txId,sender,function,inputData,label,status,result,readKeys,writeKeys,txHash");
            for (int k = 0; k < txs.size(); k++) {
                Transaction t = txs.get(k);
                Receipt r = allReceipts.get(k);
                w.printf("%d,%s,%s,%s,\"%s\",%s,%s,\"%s\",\"%s\",\"%s\",%s%n",
                        blockOf.get(k), t.getTxId(), t.getSender(), t.getFunctionName(), t.inputDataString(),
                        t.getLabel(), r.getStatus(), r.getMessage(),
                        String.join(" ", allReads.get(k)), String.join(" ", allWrites.get(k)), t.txHash());
            }
        }
        try (PrintWriter w = new PrintWriter(new FileWriter(outDir + "/blocks.csv"))) {
            w.println("index,timestamp,txCount,nonce,hashAttempts,executionTimeMs,miningTimeMs,difficultyPrefix,previousHash,hash,merkleRoot,stateRoot");
            for (int bi = 0; bi < chain.size(); bi++) {
                Block b = chain.get(bi);
                w.printf("%d,%d,%d,%d,%d,%.3f,%.3f,%s,%s,%s,%s,%s%n", b.getIndex(), b.getTimestamp(),
                        b.getTransactions().size(), b.getNonce(), attempts.get(bi), b.getExecutionTimeMs(),
                        b.getMiningTimeMs(), b.getDifficultyPrefix(), b.getPreviousHash(), b.getHash(),
                        b.getMerkleRoot(), b.getStateRoot());
            }
        }
        System.out.println("  [CSV] Wrote " + outDir + "/transactions.csv and " + outDir + "/blocks.csv");
    }

    /** Independent verification of the whole chain, including re-execution from genesis. */
    private boolean verifyChain() {
        SharedState replay = TransactionGenerator.genesisState();
        SequentialExecutor seq = new SequentialExecutor();
        String prev = repeat('0', 64);
        for (Block b : chain) {
            if (!PoWMiner.isValid(b, prev)) return false;
            if (b.getIndex() > 0) seq.execute(b.getTransactions(), replay);
            if (!replay.stateRoot().equals(b.getStateRoot())) return false;
            prev = b.getHash();
        }
        return true;
    }

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }
}
