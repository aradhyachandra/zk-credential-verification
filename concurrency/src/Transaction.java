import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Transaction — represents a single smart-contract invocation.
 * Fields:
 *   txId         — unique transaction identifier (e.g. "TX-0042")
 *   sender       — the Ethereum-style address that submitted the tx (msg.sender)
 *   functionName — one of: commitCredential, verifyProof, revokeCredential, addIssuer
 *   inputData    — the arguments passed to the function (key-value)
 *   inConflictGroup — true if the generator placed this tx in the shared
 *                  ("hot") state group used to control the conflict %
 *   label        — short human-readable tag (e.g. "honest", "malicious: forged proof")
 *
 * The state keys a transaction reads/writes are NOT hard-coded here: they are
 * produced by actually executing the contract logic (see CredentialRegistry),
 * exactly like reads/writes of a real smart contract.
 */
public class Transaction {

    private final String              txId;
    private final String              sender;
    private final String              functionName;
    private final Map<String, Object> inputData;
    private final boolean             inConflictGroup;
    private final String              label;

    public Transaction(String txId,
                       String sender,
                       String functionName,
                       Map<String, Object> inputData,
                       boolean inConflictGroup,
                       String label) {
        this.txId            = txId;
        this.sender          = sender;
        this.functionName    = functionName;
        this.inputData       = Collections.unmodifiableMap(new LinkedHashMap<>(inputData));
        this.inConflictGroup = inConflictGroup;
        this.label           = label;
    }

    // ------------------------------------------------------------------ //
    //  Getters                                                            //
    // ------------------------------------------------------------------ //

    public String              getTxId()          { return txId;            }
    public String              getSender()        { return sender;          }
    public String              getFunctionName()  { return functionName;    }
    public Map<String, Object> getInputData()     { return inputData;       }
    public boolean             isInConflictGroup(){ return inConflictGroup; }
    public String              getLabel()         { return label;           }

    public String input(String key) {
        Object v = inputData.get(key);
        return v == null ? null : v.toString();
    }

    /** Input arguments as "k=v; k=v" (used in the CSV export). */
    public String inputDataString() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : inputData.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** Transaction hash = SHA-256(txId | sender | function | inputs). Used as a Merkle leaf. */
    public String txHash() {
        return Crypto.sha256Hex(txId + "|" + sender + "|" + functionName + "|" + inputDataString());
    }

    @Override
    public String toString() {
        return String.format("TX[%s] %s -> %s(%s)", txId, sender, functionName, inputDataString());
    }
}
