import ua.ft8ua.core.*;
import java.nio.file.*;
public class Dump {
    public static void main(String[] a) throws Exception {
        Msg77 m = new Msg77();
        for (String l : Files.readAllLines(Paths.get(a[0]))) {
            if (!l.startsWith("M ")) continue;
            Ft8Tx.Prepared p = Ft8Tx.prepare(m, l.substring(2));
            StringBuilder b = new StringBuilder(), t = new StringBuilder();
            for (int v : p.c77) b.append(v);
            for (int v : p.tones) t.append(v);
            System.out.println(l.substring(2) + "\t" + b + "\t" + t + "\t" + p.ok());
        }
    }
}
