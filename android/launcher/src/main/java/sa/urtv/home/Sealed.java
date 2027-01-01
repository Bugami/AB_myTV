package sa.urtv.home;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Bugami/AB_myTV «اتصال من الجوال» and «تحكم عن بعد»: every message between a paired phone and this TV goes over a public message server
 * (Relay), so it is sealed with the key the phone took from the TV's QR code: AES-256-GCM, «s1.IV.CIPHERTEXT» in base64url. A message
 * that does not open with the key is not ours (a stranger cannot call the TV or give it orders); the time and the word used once inside it
 * keep an old one from being sent again (fresh). Plain Java, no Android: tests/SealedRun.java checks it against the phone pages' WebCrypto.
 */
public final class Sealed {
    static final long WINDOW_MS = 90_000;
    private static final int SEEN = 256;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKeySpec key;
    private final ArrayDeque<String> order = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();

    public Sealed(String keyB64url) { this.key = new SecretKeySpec(Base64.getUrlDecoder().decode(keyB64url), "AES"); }

    public static String newKey() {
        byte[] k = new byte[32];
        RANDOM.nextBytes(k);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(k);
    }

    public String seal(String text) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
            return "s1." + b.encodeToString(iv) + "." + b.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    /** the text inside, or null when it is not sealed with this key (or was changed on the way) */
    public String open(String sealed) {
        if (sealed == null || !sealed.startsWith("s1.") || sealed.length() > 200_000) return null;
        String[] p = sealed.split("\\.");
        if (p.length != 3) return null;
        try {
            Base64.Decoder d = Base64.getUrlDecoder();
            byte[] iv = d.decode(p[1]);
            if (iv.length != 12) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return new String(c.doFinal(d.decode(p[2])), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** true once for a message made within 90 s of this clock whose word was not seen yet */
    public synchronized boolean fresh(long ts, String once, long nowMs) {
        if (once == null || once.length() < 8 || once.length() > 40 || Math.abs(nowMs - ts) > WINDOW_MS) return false;
        if (!seen.add(once)) return false;
        order.add(once);
        while (order.size() > SEEN) seen.remove(order.poll());
        return true;
    }
}
