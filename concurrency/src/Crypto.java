import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Crypto — SHA-256 helpers shared by the whole simulation.
 *
 * SHA-256 is used for: block hashes (PoW), Merkle roots, state roots,
 * transaction hashes, and as a stand-in for the Poseidon hash that the
 * real project uses inside its Circom circuit.
 */
public final class Crypto {

    private static final ThreadLocal<MessageDigest> DIGEST =
            ThreadLocal.withInitial(() -> {
                try {
                    return MessageDigest.getInstance("SHA-256");
                } catch (NoSuchAlgorithmException e) {
                    throw new RuntimeException("SHA-256 not available", e);
                }
            });

    private Crypto() {}

    public static byte[] sha256(byte[] input) {
        return DIGEST.get().digest(input);
    }

    public static String sha256Hex(String input) {
        return toHex(sha256(input.getBytes(StandardCharsets.UTF_8)));
    }

    public static String toHex(byte[] bytes) {
        char[] HEX = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xff;
            out[2 * i]     = HEX[v >>> 4];
            out[2 * i + 1] = HEX[v & 0x0f];
        }
        return new String(out);
    }
}
