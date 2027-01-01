package sa.urtv.home.phone;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

import sa.urtv.home.PhoneApps;
import sa.urtv.home.Relay;
import sa.urtv.home.RemoteTopic;
import sa.urtv.home.Sealed;

/**
 * Bugami/AB_myTV «تحكم عن بعد»: the owner's orders from his paired phone, from anywhere (docs/remote/index.html, through this TV's remote
 * name on the public message servers, Relay). Only orders sealed with the TV's key and made in the last 90 s, each once (Sealed), are done:
 *   key X      a remote key, as the phone remote on the home's Wi-Fi presses it (PhoneActions.key)
 *   open PKG   the app opens now, without the PIN (the owner asked)
 *   lock PKG / unlock PKG   the app is locked behind the family PIN or no longer; a lock also brings the TV back to the home
 *   state      the TV answers with its apps and their locks, whether a PIN is set and whether the keys reach other apps
 * Each answer ({t:"done"|"state", once, ...}) goes back sealed on the same name.
 */
public final class RemoteListen {
    private static Sealed sealed;
    private static String sealedKey = "";

    private RemoteListen() {}

    private static synchronized Sealed box(Context c) {
        String k = RemoteTopic.key(c);
        if (sealed == null || !k.equals(sealedKey)) { sealed = new Sealed(k); sealedKey = k; }
        return sealed;
    }

    public static void message(Context app, String payload) {
        if (!RemoteTopic.on(app)) return;
        String text = box(app).open(payload);
        if (text == null) return;
        try {
            JSONObject m = new JSONObject(text);
            if (!"cmd".equals(m.optString("t"))) return;   // our own answers come back too
            String once = m.optString("once"), cmd = m.optString("c"), arg = m.optString("a");
            if (!box(app).fresh(m.optLong("ts"), once, System.currentTimeMillis())) return;
            String s = box(app).seal(answer(app, once, cmd, arg).put("ts", System.currentTimeMillis()).toString());
            if (s != null) Relay.send(Relay.remoteName(app), s);
        } catch (Exception ignored) { }
    }

    private static JSONObject answer(Context app, String once, String cmd, String arg) throws Exception {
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

    /** the apps (at most 60), their locks, the PIN, kids mode and the keys' reach */
    private static JSONObject state(PhoneActions actions) throws Exception {
        JSONArray apps = new JSONArray();
        Object list = actions.apps().get("apps");
        if (list instanceof List) {
            for (Object o : (List<?>) list) {
                if (apps.length() >= 60 || !(o instanceof Map)) break;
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
}
