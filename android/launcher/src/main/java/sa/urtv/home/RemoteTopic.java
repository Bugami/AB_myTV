package sa.urtv.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Bugami/AB_myTV «تحكم عن بعد»: this TV's secret name on ntfy for the owner's orders (the remote, open an app, block or unblock it) and the
 * key that signs them (RemoteAuth), both made here at random and shown only in the QR code of RemotePairActivity, behind the family PIN.
 * «مفتاح جديد» makes both again: a phone paired before can no longer give orders. Off until the owner opens that screen once.
 */
public final class RemoteTopic {
    public static final String SERVER = "https://ntfy.sh/";
    static final String PAGE = "https://bugami.github.io/AB_myTV/remote/";
    private static final String ABC = "abcdefghijkmnpqrstuvwxyz23456789";

    private RemoteTopic() {}

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences("remote", Context.MODE_PRIVATE); }

    public static synchronized String topic(Context c) { make(c); return prefs(c).getString("topic", ""); }
    public static synchronized String key(Context c) { make(c); return prefs(c).getString("key", ""); }

    /** on once the owner opened the pairing screen, until he stops it */
    public static boolean on(Context c) { return prefs(c).getBoolean("on", false); }
    static void setOn(Context c, boolean on) { prefs(c).edit().putBoolean("on", on).apply(); }

    static synchronized void renew(Context c) { prefs(c).edit().remove("topic").remove("key").commit(); make(c); }

    static String link(Context c) { return PAGE + "#t=" + topic(c) + "&k=" + key(c); }

    private static void make(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getString("topic", "").matches("abtr-[a-z0-9]{24}") && p.getString("key", "").length() == 43) return;
        SecureRandom r = new SecureRandom();
        StringBuilder t = new StringBuilder("abtr-");
        for (int i = 0; i < 24; i++) t.append(ABC.charAt(r.nextInt(ABC.length())));
        byte[] k = new byte[32];
        r.nextBytes(k);
        p.edit().putString("topic", t.toString()).putString("key", Base64.getUrlEncoder().withoutPadding().encodeToString(k)).commit();
    }
}
