package sa.urtv.home;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/**
 * Bugami/AB_myTV: RemoteAuth against the phone page's own orders (tests/remote_page.test.mjs writes them, one per line:
 * ts TAB once TAB cmd TAB arg TAB sig TAB now). Prints one word per line: accepted or refused.
 */
public final class RemoteAuthRun {
    public static void main(String[] a) throws Exception {
        RemoteAuth auth = new RemoteAuth(a[0]);
        List<String> lines = Files.readAllLines(Paths.get(a[1]));
        for (String l : lines) {
            String[] f = l.split("\t", -1);
            System.out.println(auth.accept(Long.parseLong(f[0]), f[1], f[2], f[3], f[4], Long.parseLong(f[5])) ? "accepted" : "refused");
        }
    }
}
