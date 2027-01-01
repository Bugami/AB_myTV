package sa.urtv.home;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;

import javax.net.SocketFactory;

/**
 * Bugami/AB_myTV: the least of MQTT 3.1.1 the TV needs to hear a paired phone through a public message server (Relay): connect, subscribe
 * to a few names, take messages (QoS 0), send one, and ping while nothing comes so the server keeps the line. Plain Java, no Android:
 * tests/mqtt_test.py runs it against a small server of its own. One connection per object; a failure throws and the caller connects again.
 */
public final class Mqtt {
    public interface Sink { void message(String topic, String payload); }

    private static final int KEEPALIVE_S = 60;
    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;

    private Mqtt(Socket s) throws IOException {
        socket = s;
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();
    }

    /** connects (TLS when the factory is SSLSocketFactory's) and subscribes; throws when the server does not accept */
    public static Mqtt open(SocketFactory f, String host, int port, List<String> topics) throws IOException {
        Socket s = f.createSocket();
        s.connect(new InetSocketAddress(host, port), 15000);
        s.setSoTimeout(20000);
        Mqtt m = new Mqtt(s);
        try {
            byte[] id = ("abtv-" + Long.toString(new SecureRandom().nextLong() & Long.MAX_VALUE, 36)).getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            str(b, "MQTT".getBytes(StandardCharsets.UTF_8));
            b.write(4);          // 3.1.1
            b.write(0x02);       // a clean session, no user
            b.write(KEEPALIVE_S >> 8); b.write(KEEPALIVE_S & 0xff);
            str(b, id);
            m.send(0x10, b.toByteArray());
            int[] h = m.header();
            byte[] ack = m.body(h[1]);
            if (h[0] >> 4 != 2 || ack.length < 2 || ack[1] != 0) throw new IOException("refused");
            ByteArrayOutputStream sub = new ByteArrayOutputStream();
            sub.write(0); sub.write(1);   // packet id 1
            for (String t : topics) { str(sub, t.getBytes(StandardCharsets.UTF_8)); sub.write(0); }
            m.send(0x82, sub.toByteArray());
            s.setSoTimeout(KEEPALIVE_S * 1000 / 2);
            return m;
        } catch (IOException e) {
            m.close();
            throw e;
        }
    }

    /** reads until the line breaks (then throws): messages go to the sink, a quiet half minute sends a ping, two unanswered close it */
    public void run(Sink sink) throws IOException {
        int quiet = 0;
        while (true) {
            int[] h;
            try {
                h = header();
            } catch (SocketTimeoutException e) {
                if (++quiet > 2) throw new IOException("no answer");
                send(0xC0, new byte[0]);
                continue;
            }
            quiet = 0;
            byte[] body = body(h[1]);
            if (h[0] >> 4 == 3) {   // PUBLISH
                int tl = ((body[0] & 0xff) << 8) | (body[1] & 0xff);
                int at = 2 + tl + (((h[0] >> 1) & 3) > 0 ? 2 : 0);   // a packet id only above QoS 0
                if (at > body.length) continue;
                sink.message(new String(body, 2, tl, StandardCharsets.UTF_8), new String(body, at, body.length - at, StandardCharsets.UTF_8));
            }
        }
    }

    public void publish(String topic, String payload) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        str(b, topic.getBytes(StandardCharsets.UTF_8));
        b.write(payload.getBytes(StandardCharsets.UTF_8));
        send(0x30, b.toByteArray());
    }

    /** never throws: closing a TLS line may write to it, and Android refuses that on the main thread (a screen's button) */
    public void close() {
        try { socket.close(); } catch (Exception ignored) { }
    }

    private synchronized void send(int type, byte[] body) throws IOException {
        ByteArrayOutputStream p = new ByteArrayOutputStream();
        p.write(type);
        int n = body.length;
        do { int d = n % 128; n /= 128; p.write(n > 0 ? d | 0x80 : d); } while (n > 0);
        p.write(body);
        out.write(p.toByteArray());
        out.flush();
    }

    /** {first byte, remaining length} */
    private int[] header() throws IOException {
        int t = in.read();
        if (t < 0) throw new EOFException();
        int len = 0, mul = 1, d;
        do {
            d = in.read();
            if (d < 0) throw new EOFException();
            len += (d & 127) * mul;
            mul *= 128;
            if (mul > 128 * 128 * 128 * 128) throw new IOException("length");
        } while ((d & 128) != 0);
        return new int[]{t, len};
    }

    private byte[] body(int len) throws IOException {
        if (len > 1 << 20) throw new IOException("too long");
        byte[] b = new byte[len];
        int old = socket.getSoTimeout();
        socket.setSoTimeout(20000);   // a packet that started comes whole
        try { in.readFully(b); } finally { socket.setSoTimeout(old); }
        return b;
    }

    private static void str(ByteArrayOutputStream b, byte[] s) {
        b.write(s.length >> 8); b.write(s.length & 0xff);
        b.write(s, 0, s.length);
    }
}
