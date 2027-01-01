package sa.urtv.home;

import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/**
 * Bugami/AB_myTV «اتصال من الجوال»: what comes on this TV's call name (Relay): a paired phone's call opens CallActivity over whatever plays
 * (the home app may start a screen from behind, as MessageActivity does), its «bye» closes it. Only messages sealed with the TV's key
 * (Sealed) and made in the last 90 s count; the TV's answer goes back sealed the same way.
 */
final class CallListen {
    private static Sealed sealed;
    private static String sealedKey = "";

    private CallListen() {}

    private static synchronized Sealed box(Context c) {
        String k = CallTopic.key(c);
        if (sealed == null || !k.equals(sealedKey)) { sealed = new Sealed(k); sealedKey = k; }
        return sealed;
    }

    static void message(Context app, String payload) {
        if (!CallTopic.on(app)) return;
        String text = box(app).open(payload);
        if (text == null) return;   // not sealed with our key: not from a paired phone, or our own answer's echo
        JSONObject m;
        try { m = new JSONObject(text); } catch (Exception e) { return; }
        String t = m.optString("t"), id = m.optString("id");
        if (id.isEmpty() || id.length() > 40 || "tv".equals(m.optString("from"))) return;
        if (!box(app).fresh(m.optLong("ts"), t + ":" + id, System.currentTimeMillis())) return;
        if ("offer".equals(t) && m.optString("sdp").length() > 20) {
            wake(app);
            app.startActivity(new Intent(app, CallActivity.class).putExtra(CallActivity.EXTRA_OFFER, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } else if ("bye".equals(t)) {
            CallActivity.bye(id);
        }
    }

    /**
     * The screensaver (a dream) stays over any screen that opens: a wake lock that wakes the TV ends it, as a key press would, and turns the
     * screen back on if it had only dimmed. Held 10 s; the call screen then keeps the screen on by itself.
     */
    @SuppressWarnings("deprecation")
    private static void wake(Context app) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "UrTV:call").acquire(10000);
        } catch (RuntimeException ignored) { }
    }

    /** a message from the TV (the answer, or «bye» from the TV) to the phone, sealed; the TV's time goes in it */
    static void send(Context c, String message) {
        try {
            JSONObject m = new JSONObject(message).put("ts", System.currentTimeMillis()).put("from", "tv");
            String s = box(c).seal(m.toString());
            if (s != null) Relay.send(Relay.callName(c), s);
        } catch (Exception ignored) { }
    }
}
