package sa.urtv.home;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLSocketFactory;

import sa.urtv.home.phone.RemoteListen;

/**
 * Bugami/AB_myTV: the line to the paired phones for «اتصال من الجوال» (CallListen) and «تحكم عن بعد» (RemoteListen), through two free
 * public MQTT servers at once (EMQX's and HiveMQ's, over TLS), so one down still leaves the other. ntfy.sh, the first choice, refused the
 * owner's phone every message it sent. Each thread keeps its server's line, listens on this TV's two secret names (abtv/NAME), and hands
 * what comes to the two listeners; their answers go out on every server the TV is connected to. What travels is sealed (Sealed).
 */
public final class Relay {
    static final String[][] BROKERS = {{"broker.emqx.io", "8883"}, {"broker.hivemq.com", "8883"}};
    private static final List<Mqtt> up = new ArrayList<>();
    private static Context app;
    private static volatile int gen;
    private static final List<Thread> threads = new ArrayList<>();

    private Relay() {}

    public static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (!threads.isEmpty()) return;
        final int mine = ++gen;
        for (final String[] b : BROKERS) {
            Thread t = new Thread(new Runnable() { @Override public void run() { loop(mine, b[0], Integer.parseInt(b[1])); } }, "UrTVRelay");
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
    }

    /** after a new name or key, or a switch: the lines on the old names close, new ones open */
    public static synchronized void restart(Context c) {
        gen++;
        for (Thread t : threads) t.interrupt();
        threads.clear();
        final List<Mqtt> old;
        synchronized (up) { old = new ArrayList<>(up); up.clear(); }
        // the pairing screens call this from a button: the old lines are closed off the main thread (a TLS close writes to the network,
        // which Android refuses there; it took the «تحكم عن بعد» screen down right after the PIN)
        new Thread(new Runnable() { @Override public void run() { for (Mqtt m : old) m.close(); } }, "UrTVRelayClose").start();
        start(c);
    }

    public static String callName(Context c) { return "abtv/" + CallTopic.topic(c); }
    public static String remoteName(Context c) { return "abtv/" + RemoteTopic.topic(c); }

    /** a sealed message to one of the names, on every server the TV is connected to */
    public static void send(final String name, final String sealed) {
        final List<Mqtt> now;
        synchronized (up) { now = new ArrayList<>(up); }
        new Thread(new Runnable() { @Override public void run() {
            for (Mqtt m : now) { try { m.publish(name, sealed); } catch (Exception ignored) { } }
        } }, "UrTVRelaySend").start();
    }

    private static void loop(int mine, String host, int port) {
        long wait = 5000;
        while (mine == gen) {
            boolean call = CallTopic.on(app), remote = RemoteTopic.on(app);
            if (!call && !remote) { pause(30000); continue; }
            final String callName = callName(app), remoteName = remoteName(app);
            List<String> names = new ArrayList<>();
            if (call) names.add(callName);
            if (remote) names.add(remoteName);
            Mqtt m = null;
            try {
                m = Mqtt.open(SSLSocketFactory.getDefault(), host, port, names);
                synchronized (up) { up.add(m); }
                wait = 5000;
                m.run(new Mqtt.Sink() { @Override public void message(String topic, String payload) {
                    if (topic.equals(callName)) CallListen.message(app, payload);
                    else if (topic.equals(remoteName)) RemoteListen.message(app, payload);
                } });
            } catch (Exception e) {
                // the line broke or never came: again after a wait
            } finally {
                if (m != null) { synchronized (up) { up.remove(m); } m.close(); }
            }
            if (mine != gen) return;
            pause(wait);
            wait = Math.min(60000, wait * 2);
        }
    }

    private static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
