import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SharedState — the contract's on-chain storage (world state).
 *
 * The four Solidity mappings of CredentialRegistry.sol share one key space, using prefixes:
 *   isIssuer:<address>     -> Boolean  (authorised universities)
 *   issuerOf:<commitment>  -> String   (commitment -> issuing university)
 *   revoked:<commitment>   -> Boolean  (revocation status)
 *   usedNonces:<nonce>     -> Boolean  (used verification nonces, anti-replay)
 *
 * Every key carries a version number. Each write creates a new immutable
 * Versioned object, so a reader always sees a consistent (value, version)
 * pair. The optimistic concurrent miner uses the versions to detect
 * conflicts (see TxContext.validate()).
 */
public class SharedState implements StateView {

    /** Immutable (value, version) pair for one storage slot. */
    public static final class Versioned {
        final Object value;
        final long   version;
        Versioned(Object value, long version) {
            this.value   = value;
            this.version = version;
        }
    }

    private final ConcurrentHashMap<String, Versioned> slots;

    public SharedState() {
        this.slots = new ConcurrentHashMap<>();
    }

    private SharedState(ConcurrentHashMap<String, Versioned> slots) {
        this.slots = slots;
    }

    // ------------------------------------------------------------------ //
    //  StateView (direct access — used by sequential execution)           //
    // ------------------------------------------------------------------ //

    @Override
    public Object get(String key) {
        Versioned v = slots.get(key);
        return v == null ? null : v.value;
    }

    @Override
    public void put(String key, Object value) {
        slots.compute(key, (k, old) -> new Versioned(value, old == null ? 1 : old.version + 1));
    }

    // ------------------------------------------------------------------ //
    //  Versioned access (used by the optimistic concurrent miner)         //
    // ------------------------------------------------------------------ //

    /** Consistent snapshot of one slot (null if the key was never written). */
    public Versioned read(String key) {
        return slots.get(key);
    }

    /** Current version of a key; 0 if it has never been written. */
    public long getVersion(String key) {
        Versioned v = slots.get(key);
        return v == null ? 0 : v.version;
    }

    // ------------------------------------------------------------------ //
    //  Utilities                                                          //
    // ------------------------------------------------------------------ //

    /** Deep copy (values are immutable) — every experiment run starts from the same genesis state. */
    public SharedState copy() {
        return new SharedState(new ConcurrentHashMap<>(slots));
    }

    public int size() {
        return slots.size();
    }

    /**
     * State root = SHA-256 over all (key = value) pairs in sorted key order.
     * Two executions produced the same final state iff their state roots match;
     * this is how the validator checks the miner's block.
     */
    public String stateRoot() {
        List<String> keys = new ArrayList<>(slots.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder(keys.size() * 48);
        for (String k : keys) {
            sb.append(k).append('=').append(slots.get(k).value).append(';');
        }
        return Crypto.sha256Hex(sb.toString());
    }

    /** Count of entries per mapping prefix, e.g. "issuerOf" -> 1900. */
    public Map<String, Integer> countByPrefix() {
        Map<String, Integer> m = new java.util.TreeMap<>();
        for (String k : slots.keySet()) {
            String p = k.substring(0, k.indexOf(':'));
            m.merge(p, 1, Integer::sum);
        }
        return m;
    }
}
