package sa.urtv.home.phone;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import sa.urtv.home.PhoneApps;
import sa.urtv.home.RemoteAuth;
import sa.urtv.home.RemoteTopic;

/**
 * Bugami/AB_myTV «تحكم عن بعد»: the owner's orders from his paired phone, from anywhere (docs/remote/index.html, through this TV's secret
 * name on ntfy, RemoteTopic). Only orders signed with the TV's key (RemoteAuth) are done:
 *   key X      a remote key, as the phone remote on the home's Wi-Fi presses it (PhoneActions.key)
 *   open PKG   the app opens now, without the PIN (the owner asked)
 *   lock PKG / unlock PKG   the app is locked behind the family PIN or no longer; a lock also brings the TV back to the home
 *   state      the TV answers with its apps and their locks, whether a PIN is set and whether the keys reach other apps
 * The answer to each order ({t:"done"|"state", once, ...}) goes to the same name; it is never signed: the page only shows it.
 */
public final class RemoteListen implements Runnable {
    private static Thread thread;
    private static Context app;
    private static volatile int gen;
    private final int mine;

    private RemoteListen(int mine) { this.mine = mine; }

    public static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (thread != null && thread.isAlive()) return;
        thread = new Thread(new RemoteListen(++gen), "UrTVRemote");
        thread.setDaemon(true);
        thread.start();
    }

    public static synchronized void restart(Context c) {
        gen++;
        if (thread != null) thread.interrupt();
        thread = null;
        start(c);
    }

    @Override public void run() {
        String last = String.valueOf(System.currentTimeMillis() / 1000 - 10);
        long wait = 5000;
        RemoteAuth auth = null;
        String authKey = "";
        while (mine == gen) {
            if (!RemoteTopic.on(app)) { pause(30000); continue; }
            String topic = RemoteTopic.topic(app), key = RemoteTopic.key(app);
            if (auth == null || !key.equals(authKey)) { auth = new RemoteAuth(key); authKey = key; }
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(RemoteTopic.SERVER + topic + "/json?since=" + last).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(150000);
                h.setRequestProperty("User-Agent", "AB_myTV");
                BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8));
                wait = 5000;
                String line;
                while (mine == gen && (line = r.readLine()) != null) {
                    JSONObject e = new JSONObject(line);
                    if (!"message".equals(e.optString("event"))) continue;
                    last = e.optString("id", last);
                    JSONObject m;
                    try { m = new JSONObject(e.optString("message")); } catch (Exception x) { continue; }
                    if (!"cmd".equals(m.optString("t"))) continue;
                    String once = m.optString("once"), cmd = m.optString("c"), arg = m.optString("a");
                    if (!auth.accept(m.optLong("ts"), once, cmd, arg, m.optString("s"), System.currentTimeMillis())) continue;
                    send(topic, answer(once, cmd, arg));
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

    private static JSONObject answer(String once, String cmd, String arg) throws Exception {
        JSONObject out = new JSONObject().put("once", once);
        PhoneActions actions = new PhoneActions(app);
        switch (cmd) {
            case "key": {
                Actions.Result r = actions.key(arg);
                return out.put("t", "done").put("ok", r.ok).put("code", r.code);
            }
            case "open": {
                String r = PhoneApps.openAsOwner(app, arg);
                return out.put("t", "done").put("ok", "opened".equals(r)).put("code", r);
            }
            case "lock": case "unlock": {
                String r = PhoneApps.setLockAsOwner(app, arg, cmd.equals("lock"));
                out.put("t", "done").put("ok", "done".equals(r)).put("code", r);
                return out.put("state", state(actions));
            }
            case "state":
                return out.put("t", "state").put("state", state(actions));
            default:
                return out.put("t", "done").put("ok", false).put("code", "unknown");
        }
    }

    /** the apps (at most 40, a message stays under ntfy's 4 KB), their locks, the PIN, kids mode and the keys' reach */
    private static JSONObject state(PhoneActions actions) throws Exception {
        JSONArray apps = new JSONArray();
        Object list = actions.apps().get("apps");
        if (list instanceof List) {
            for (Object o : (List<?>) list) {
                if (apps.length() >= 40 || !(o instanceof Map)) break;
                Map<?, ?> a = (Map<?, ?>) o;
                String name = String.valueOf(a.get("name"));
                apps.put(new JSONObject().put("p", String.valueOf(a.get("pkg"))).put("n", name.length() > 24 ? name.substring(0, 24) : name)
                        .put("l", Boolean.TRUE.equals(a.get("locked"))));
            }
        }
        Map<String, Object> f = actions.family();
        return new JSONObject().put("apps", apps).put("pin", Boolean.TRUE.equals(f.get("pin_set"))).put("kids", Boolean.TRUE.equals(f.get("kids")))
                .put("keys", PhoneApps.dpadEverywhere());
    }

    private static void send(String topic, JSONObject m) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(RemoteTopic.SERVER + topic).openConnection();
            h.setConnectTimeout(15000);
            h.setReadTimeout(15000);
            h.setDoOutput(true);
            h.setRequestMethod("POST");
            h.setRequestProperty("User-Agent", "AB_myTV");
            try (OutputStream o = h.getOutputStream()) { o.write(m.toString().getBytes(StandardCharsets.UTF_8)); }
            h.getResponseCode();
        } catch (Exception ignored) {
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
