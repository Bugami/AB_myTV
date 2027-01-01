package sa.urtv.home;

import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Bugami/AB_myTV «اتصال من الجوال»: one thread in the home's process that keeps a stream open to this TV's topic on ntfy (CallTopic) and
 * opens CallActivity over whatever plays when a phone calls (the home app may start a screen from behind, as MessageActivity does).
 * A message older than a minute is not a call any more; «bye» from the phone closes the call. Network errors wait 5 s, then up to a minute.
 */
final class CallListen implements Runnable {
    private static final long FRESH_S = 60;
    private static Thread thread;
    private static Context app;
    private static volatile int gen;
    private final int mine;

    private CallListen(int mine) { this.mine = mine; }

    static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (thread != null && thread.isAlive()) return;
        thread = new Thread(new CallListen(++gen), "UrTVCall");
        thread.setDaemon(true);
        thread.start();
    }

    /** after «رمز جديد» or the switch: the stream on the old name stops, a new one starts (or none, switched off) */
    static synchronized void restart(Context c) {
        gen++;
        if (thread != null) thread.interrupt();
        thread = null;
        start(c);
    }

    @Override public void run() {
        String last = String.valueOf(System.currentTimeMillis() / 1000 - 20);
        long wait = 5000;
        while (mine == gen) {
            if (!CallTopic.on(app)) { pause(60000); continue; }
            String topic = CallTopic.topic(app);
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(CallTopic.SERVER + topic + "/json?since=" + last).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(150000);   // ntfy sends a keepalive every 45 s
                h.setRequestProperty("User-Agent", "AB_myTV");
                BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8));
                wait = 5000;
                String line;
                while (mine == gen && (line = r.readLine()) != null) {
                    JSONObject e = new JSONObject(line);
                    if (!"message".equals(e.optString("event"))) continue;
                    last = e.optString("id", last);
                    if (System.currentTimeMillis() / 1000 - e.optLong("time") > FRESH_S) continue;
                    handle(e.optString("message"));
                }
            } catch (Exception e) {
                if (mine != gen) return;
                pause(wait);
                wait = Math.min(60000, wait * 2);
            } finally {
                if (h != null) h.disconnect();
            }
        }
    }

    private static void handle(String message) {
        JSONObject m;
        try { m = new JSONObject(message); } catch (Exception e) { return; }
        String t = m.optString("t"), id = m.optString("id");
        if (id.isEmpty() || id.length() > 40) return;
        if ("offer".equals(t) && m.optString("sdp").length() > 20) {
            wake();
            app.startActivity(new Intent(app, CallActivity.class).putExtra(CallActivity.EXTRA_OFFER, message)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } else if ("bye".equals(t) && !"tv".equals(m.optString("from"))) {
            CallActivity.bye(id);
        }
    }

    /**
     * The screensaver (a dream) stays over any screen that opens: a wake lock that wakes the TV ends it, as a key press would, and turns the
     * screen back on if it had only dimmed. Held 10 s; the call screen then keeps the screen on by itself.
     */
    @SuppressWarnings("deprecation")
    private static void wake() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "UrTV:call").acquire(10000);
        } catch (RuntimeException ignored) { }
    }

    /** one message to this TV's topic (the answer, or «bye» from the TV), off the main thread */
    static void send(Context c, final String message) {
        final String topic = CallTopic.topic(c);
        new Thread(new Runnable() { @Override public void run() {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(CallTopic.SERVER + topic).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(15000);
                h.setDoOutput(true);
                h.setRequestMethod("POST");
                h.setRequestProperty("User-Agent", "AB_myTV");
                byte[] b = message.getBytes(StandardCharsets.UTF_8);
                try (OutputStream o = h.getOutputStream()) { o.write(b); }
                h.getResponseCode();
            } catch (Exception ignored) {
            } finally {
                if (h != null) h.disconnect();
            }
        } }, "UrTVCallSend").start();
    }

    private static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
