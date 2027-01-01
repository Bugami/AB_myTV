package sa.urtv.home;

import java.util.Arrays;

import javax.net.SocketFactory;

/** Bugami/AB_myTV: Mqtt against tests/mqtt_test.py's small server: subscribes to two names, answers each message on the first with «re:». */
public final class MqttRun {
    public static void main(String[] a) throws Exception {
        final Mqtt m = Mqtt.open(SocketFactory.getDefault(), "127.0.0.1", Integer.parseInt(a[0]), Arrays.asList("abtv/a", "abtv/b"));
        java.io.PrintStream out = new java.io.PrintStream(System.out, true, "UTF-8");
        out.println("connected");
        m.run(new Mqtt.Sink() { @Override public void message(String topic, String payload) {
            out.println("got " + topic + " " + payload.length());
            try { m.publish("abtv/a", "re:" + payload); } catch (Exception e) { out.println("publish failed"); }
        } });
    }
}
