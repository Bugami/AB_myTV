package sa.urtv.home;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Bugami/AB_myTV: Sealed as the phone pages' tests talk to it, one line in, one line out:
 *   open S            the text inside, or NULL
 *   seal TEXT         a sealed message
 *   fresh TS ONCE NOW yes or no
 */
public final class SealedRun {
    public static void main(String[] a) throws Exception {
        Sealed s = new Sealed(a[0]);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        java.io.PrintStream out = new java.io.PrintStream(System.out, true, "UTF-8");   // the text inside is Arabic
        String l;
        while ((l = in.readLine()) != null) {
            String r;
            if (l.startsWith("open ")) { String t = s.open(l.substring(5)); r = t == null ? "NULL" : t; }
            else if (l.startsWith("seal ")) r = s.seal(l.substring(5));
            else if (l.startsWith("fresh ")) { String[] f = l.split(" "); r = s.fresh(Long.parseLong(f[1]), f[2], Long.parseLong(f[3])) ? "yes" : "no"; }
            else r = "?";
            out.println(r.replace("\n", "\\n"));
        }
    }
}
