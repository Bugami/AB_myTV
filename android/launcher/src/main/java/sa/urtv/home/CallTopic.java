package sa.urtv.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

/**
 * Bugami/AB_myTV «اتصال من الجوال»: this TV's secret name on the public message servers (Relay), where a phone's call (its WebRTC offer)
 * and the TV's answer meet, and the key that seals them (Sealed). Both are made here at random once and never leave the TV but in its QR
 * code (CallPairActivity), so only a phone that scanned it can call; «رمز جديد» makes both again, and a phone with the old ones can no
 * longer call. The picture and the voice go from the phone to the TV directly (or through the phone's relay), encrypted by WebRTC: the
 * servers only ever carry the two short sealed messages that set the call up.
 */
final class CallTopic {
    static final String PAGE = "https://bugami.github.io/AB_myTV/call/";
    private static final String ABC = "abcdefghijkmnpqrstuvwxyz23456789";

    private CallTopic() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("call", Context.MODE_PRIVATE); }

    static synchronized String topic(Context c) {
        String t = prefs(c).getString("topic", "");
        if (!valid(t) || prefs(c).getString("key", "").length() != 43) {
            t = fresh();
            prefs(c).edit().putString("topic", t).putString("key", Sealed.newKey()).commit();
        }
        return t;
    }

    static synchronized String key(Context c) { topic(c); return prefs(c).getString("key", ""); }

    /** «رمز جديد»: a new name; the phones with the old one can no longer call */
    static synchronized String renew(Context c) {
        String t = fresh();
        prefs(c).edit().putString("topic", t).putString("key", Sealed.newKey()).commit();
        return t;
    }

    /** «استقبال الاتصال»: on by default */
    static boolean on(Context c) { return prefs(c).getBoolean("on", true); }
    static void setOn(Context c, boolean on) { prefs(c).edit().putBoolean("on", on).apply(); }

    /** the phone's page with this TV's name and key after the # (never sent to any server by the browser) */
    static String link(Context c) { return PAGE + "#t=" + topic(c) + "&k=" + key(c); }

    static boolean valid(String t) { return t != null && t.matches("abtv-[a-z0-9]{24}"); }

    static String fresh() {
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder("abtv-");
        for (int i = 0; i < 24; i++) b.append(ABC.charAt(r.nextInt(ABC.length())));
        return b.toString();
    }
}
