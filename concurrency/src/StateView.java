/**
 * StateView — the only way the smart contract touches blockchain state.
 *
 * Two implementations:
 *   SharedState — direct reads/writes (sequential execution, validators)
 *   TxContext   — buffered, version-tracked reads/writes (optimistic
 *                 concurrent miner); validated at commit time.
 *
 * Because the contract code is written once against this interface, the
 * sequential and concurrent executors run IDENTICAL contract logic.
 */
public interface StateView {
    Object get(String key);
    void   put(String key, Object value);
}
