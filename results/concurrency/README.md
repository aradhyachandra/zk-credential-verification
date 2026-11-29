# Concurrency results: CredentialRegistry transactions

These results were produced on 2026-11-20 by `concurrency/run_experiments.sh` (Java 24.0.2, macOS, Apple silicon, 8 cores: 4 performance + 4 efficiency).

## What is measured

- **Code:** blocks contain CredentialRegistry transactions (addIssuer, commitCredential, verifyProof, revokeCredential). They run on `concurrency/src/CredentialRegistry.java`, a Java model of `contracts/CredentialRegistry.sol` with the same mappings, checks, check order and revert messages.
- **Executors compared:**
  - serial miner
  - optimistic STM concurrent miner, which builds the Block Graph
  - serial validator, running in the miner's commit order
  - Block-Graph concurrent validator
- **Validity check:** every run checks that both validators reproduce the miner's state root (`validRuns` = 15/15 everywhere).
- **Method:** as in the mid-sem, following OptSmart (Anjana et al., Distributed and Parallel Databases 2024).
  - 3 warm-up runs are discarded before each configuration, plus one JVM-wide warm-up pass.
  - Reported numbers are the median of 15 measured runs, with the IQR in the CSVs.
  - Speedup = median serial time / median concurrent time.
  - Experiment B picks the thread count for A and C, whichever of 8 and 16 is faster: 8 was chosen.
- **Checks before the run:** `registry_test_output.txt` has 69/69 passing.
  - The 21 Solidity end-to-end cases give the same outcome and the same revert message in Java.
  - Serial equivalence holds for 48 configurations (N 50 to 500, conflict 10 to 90 %, 2/8/16 threads, 5 seeds each).

## Changes from the mid-sem model

1. **Storage:** only the contract's four mappings (`isIssuer`, `issuerOf`, `revoked`, `usedNonces`). The mid-sem's extra per-issuer `active` counter is gone.
2. **Commitment:** `commitCredential` takes the commitment, which the university computes off-chain, as on Sepolia. It requires a non-zero value that is not already stored.
3. **verifyProof checks:** same order as Solidity: expiry, known, not revoked, nonce unused, then the proof check. The proof is bound to (commitment, threshold, nonce, msg.sender, expiry).
4. **addIssuer:** rejects the zero address.
5. **Simulated cost:** proportional to the measured local-EVM gas of each function (45,150 / 47,998 / 275,145 / 48,109). The 21,000 intrinsic part is charged on every call. The rest is charged only when the call reaches its state update or the pairing check, so early reverts are cheap.
6. **Conflict group:** built from real contract state.
   - `addIssuer(HOT)` writes `isIssuer[HOT]`, which `commitCredential` by HOT reads.
   - `revokeCredential(HC_j)` writes `revoked[HC_j]`, which `verifyProof(HC_j)` reads.
   - Measured conflict % equals the target in every configuration.
7. **Attack set** in the 400-transaction PoW chain (`transactions.csv`, `blocks.csv`): the same attacks as the Sepolia test. All 16 revert with the expected reason, and all 384 honest transactions succeed.

## Caveats

- **The 1-thread "concurrent" run is faster than serial** (1.17× miner, 1.15× validator in Experiment B, and 1.05–1.10× in the 1-thread baselines for A and C), although it does the same work plus STM overhead. This is a measurement effect, not parallelism; most likely the pool thread and the main thread are scheduled differently on this laptop's mixed performance/efficiency cores. The top-level README therefore also reports speedup against the 1-thread concurrent run. For A and C, that baseline comes from a separate run on the same blocks (`experiment_A_1thread.csv`, `experiment_C_1thread.csv`, `baseline_1thread_output.txt`).
- **Serial time falls at high conflict** (53.4 ms at 10 % vs 39.0 ms at 90 %). In the hot group, many verifies hit a credential that was revoked earlier in the block and revert before the pairing check, as they would on-chain.
- **The Groth16 check is modelled** by a hash binding and a CPU cost. Real pairing verification is not run in Java.

## Files

- `experiment_A.csv`, `experiment_B.csv`, `experiment_C.csv`: one row per configuration.
- `exp_a.png`, `exp_b.png`, `exp_c.png`: graphs from `concurrency/plot_results.py`.
- `final_run_output.txt`: full console output.
- `registry_test_output.txt`: correctness checks.
- `transactions.csv`, `blocks.csv`: the 400-transaction PoW chain.
