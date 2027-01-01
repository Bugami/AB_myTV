package sa.urtv.home;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Bugami/AB_myTV «تحكم عن بعد»: is this order from the owner's paired phone? Each order carries the time it was made, a word used once and
 * HMAC-SHA256 of «time|once|order|argument» with the key the phone took from the TV's QR code (RemoteTopic). An order more than 90 s
 * from the TV's clock, one whose word was seen already, or one whose signature is not the key's is refused. Plain Java, no Android:
 * tests/RemoteAuthRun.java checks it against the phone page's own signing.
 */
public final class RemoteAuth {
    static final long WINDOW_MS = 90_000;
    private static final int SEEN = 256;
    private final byte[] key;
    private final ArrayDeque<String> order = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();

    public RemoteAuth(String keyB64url) { this.key = Base64.getUrlDecoder().decode(keyB64url); }

    public static String sign(String keyB64url, long ts, String once, String cmd, String arg) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(keyB64url), "HmacSHA256"));
            byte[] h = mac.doFinal((ts + "|" + once + "|" + cmd + "|" + arg).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(h);
        } catch (Exception e) {
            return "";
        }
    }

    /** true once for a good order; false for a bad signature, an old or future time, a word used already, or a missing part */
    public synchronized boolean accept(long ts, String once, String cmd, String arg, String sig, long nowMs) {
        if (once == null || cmd == null || arg == null || sig == null || once.length() < 8 || once.length() > 40) return false;
        if (Math.abs(nowMs - ts) > WINDOW_MS) return false;
        String want;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            want = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((ts + "|" + once + "|" + cmd + "|" + arg).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return false;
        }
        if (!MessageDigest.isEqual(want.getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) return false;
        if (!seen.add(once)) return false;
        order.add(once);
        while (order.size() > SEEN) seen.remove(order.poll());
        return true;
    }
}
