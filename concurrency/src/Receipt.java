/**
 * Receipt — outcome of executing one transaction (like an Ethereum
 * transaction receipt): SUCCESS with an output, or REVERTED with the
 * require() message that failed. A reverted transaction changes no state.
 */
public class Receipt {

    public enum Status { SUCCESS, REVERTED }

    private final String txId;
    private final Status status;
    private final String message;   // output (e.g. commitment) or revert reason

    private Receipt(String txId, Status status, String message) {
        this.txId    = txId;
        this.status  = status;
        this.message = message;
    }

    public static Receipt success(String txId, String output) { return new Receipt(txId, Status.SUCCESS, output); }
    public static Receipt revert(String txId, String reason)  { return new Receipt(txId, Status.REVERTED, reason); }

    public String  getTxId()     { return txId;    }
    public Status  getStatus()   { return status;  }
    public String  getMessage()  { return message; }
    public boolean isSuccess()   { return status == Status.SUCCESS; }

    @Override
    public String toString() {
        return txId + " " + status + (message == null ? "" : " (" + message + ")");
    }
}
