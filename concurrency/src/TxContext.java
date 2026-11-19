import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * TxContext — a transaction's private workspace in the optimistic
 * (STM-style) concurrent miner.
 *
 *  - get(): reads from shared state and records the version it saw
 *           (the read-set). Reads its own buffered writes first.
 *  - put(): buffers the write locally (the write-set); shared state is
 *           NOT modified during execution.
 *  - validate(): at commit time, checks that every key in the read-set
 *           still has the version that was read. If another transaction
 *           committed a write to any of those keys in the meantime, this
 *           transaction executed on stale data -> abort and retry.
 *  - apply(): publishes the buffered writes to shared state.
 *
 * validate()+apply() run inside the miner's short commit critical section,
 * so the committed transactions are equivalent to a serial execution in
 * commit order (conflict-serializability).
 */
public class TxContext implements StateView {

    private final SharedState              shared;
    private final Map<String, Long>        readVersions = new LinkedHashMap<>();
    private final Map<String, Object>      writeBuffer  = new LinkedHashMap<>();

    public TxContext(SharedState shared) {
        this.shared = shared;
    }

    @Override
    public Object get(String key) {
        if (writeBuffer.containsKey(key)) {
            return writeBuffer.get(key);              // read-your-own-write
        }
        SharedState.Versioned v = shared.read(key);   // consistent (value, version) snapshot
        long version = (v == null) ? 0 : v.version;
        readVersions.putIfAbsent(key, version);       // remember FIRST version seen
        return v == null ? null : v.value;
    }

    @Override
    public void put(String key, Object value) {
        writeBuffer.put(key, value);
    }

    /** Commit-time validation: has any key we read been overwritten since? */
    public boolean validate() {
        for (Map.Entry<String, Long> e : readVersions.entrySet()) {
            if (shared.getVersion(e.getKey()) != e.getValue()) {
                return false;                          // conflict -> abort
            }
        }
        return true;
    }

    /** Publish buffered writes to shared state. */
    public void apply() {
        for (Map.Entry<String, Object> e : writeBuffer.entrySet()) {
            shared.put(e.getKey(), e.getValue());
        }
    }

    /** A reverted transaction must leave no state changes behind. */
    public void discardWrites() {
        writeBuffer.clear();
    }

    public Set<String> readKeys()  { return Collections.unmodifiableSet(readVersions.keySet()); }
    public Set<String> writeKeys() { return Collections.unmodifiableSet(writeBuffer.keySet());  }
}
