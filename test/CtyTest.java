import ua.ft8ua.core.Cty;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Країни за позивним: граничні випадки 1.0 + журнал US2YW (DXCC з журналу — від QRZ/LoTW) потоком; лічба DXCC за номером. */
public class CtyTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    public static void main(String[] a) throws Exception {
        Path d = Paths.get(a[0]);
        Cty cty = Cty.load(Files.readAllBytes(d.resolve("ua_cty.dat")), Files.readAllBytes(d.resolve("ua_cty_adif.txt")), Files.readAllBytes(Paths.get(a[1])));
        c("довідник: " + cty.size() + " префіксів, версія " + cty.version, cty.loaded() && cty.size() > 20000 && cty.version.matches("\\d{8}")); // 27.11: було «SION» з «=VERSION»
        String[][] cases = {{"UT3UTX", "288", "Україна"}, {"US2YW", "288", "Україна"}, {"DL2AA", "230", "Німеччина"}, {"K1ABC", "291", "США"},
                {"KE5I/SV8", "236", null}, {"N9ZTC/PY4", "108", null}, {"EA8/DL1ABC", "29", null}, {"UA0QNI/3", "54", null}, {"DL1ABC/P", "230", null},
                {"W1AW/MM", "0", ""}, {"<...>", "0", ""}, {"JA2BB", "339", null}};
        for (String[] t : cases) {
            int dx = cty.dxcc(t[0]);
            String nm = cty.country(t[0], false);
            c(t[0] + " → DXCC " + dx + " «" + nm + "» " + cty.flag(nm), dx == Integer.parseInt(t[1]) && (t[2] == null || nm.equals(t[2])));
        }
        c("область (як 1.0): UT3UTX → " + Cty.oblastOf("UT3UTX") + ", UT5TA → " + Cty.oblastOf("UT5TA") + ", UR5UAA → " + Cty.oblastOf("UR5UAA") + ", UU9JK → " + Cty.oblastOf("UU9JK"),
                "Київ".equals(Cty.oblastOf("UT3UTX")) && "Хмельницька обл.".equals(Cty.oblastOf("UT5TA")) && "Київська обл.".equals(Cty.oblastOf("UR5UAA")) && "Севастополь".equals(Cty.oblastOf("UU9JK")));
        String[] ru = {"RA3ABC", "R7AA", "UA9XYZ", "UI8A", "EW1AA", "EU1A", "DL/RA3ABC", "RA3ABC/P", "UA0QNI/3"};
        String[] ok = {"UT3UTX", "UR5ABC", "UN7AA", "4L1A", "ES1AA", "EA8/DL1ABC", "E71A", "<...>", "UJ8A"};
        boolean allRu = true, noneOk = true;
        for (String x : ru) if (!ua.ft8ua.core.Block.isRuBy(x)) { allRu = false; System.out.println("    не заблоковано: " + x); }
        for (String x : ok) if (ua.ft8ua.core.Block.isRuBy(x)) { noneOk = false; System.out.println("    зайве блокування: " + x); }
        c("росія/білорусь заблоковані завжди (зокрема складені позивні), інші — ні", allRu && noneOk);
        c("позивні на Q — хибні розшифровки", ua.ft8ua.core.Block.qCall("QG7IDA/R") && !ua.ft8ua.core.Block.qCall("G7IDA"));
        ua.ft8ua.core.Block bl = new ua.ft8ua.core.Block(cty);
        bl.hiddenDxcc = new HashSet<>(Arrays.asList(291));
        bl.hiddenPrefixes = Arrays.asList("UN7");
        ua.ft8ua.core.Rx cq = new ua.ft8ua.core.Rx("CQ K1ABC FN42", -5, 0, 1000, 0, 14074000, false), toUs = new ua.ft8ua.core.Rx("K1ABC DL2AA -05", -5, 0, 1000, 0, 14074000, false),
                un = new ua.ft8ua.core.Rx("CQ UN7AA MN83", -5, 0, 1000, 0, 14074000, false), de = new ua.ft8ua.core.Rx("CQ DL2AA JN58", -5, 0, 1000, 0, 14074000, false),
                ruTo = new ua.ft8ua.core.Rx("RA3ABC DL2AA -05", -5, 0, 1000, 0, 14074000, false);
        c("приховані країни/префікси: CQ США і UN7 сховано, відповідь DL до США сховано, CQ DL видно; DL → RA сховано", bl.drop(cq) && bl.drop(toUs) && bl.drop(un) && !bl.drop(de) && bl.drop(ruTo));
        if (a.length > 2 && new File(a[2]).exists()) {
            long all = 0, withDx = 0, same = 0;
            Set<Integer> mine = new HashSet<>(), theirs = new HashSet<>();
            Map<String, Integer> diffs = new TreeMap<>();
            try (Reader rd = new InputStreamReader(new BufferedInputStream(new FileInputStream(a[2]), 1 << 16), StandardCharsets.UTF_8)) {
                Map<String, String> rec = new HashMap<>();
                StringBuilder tag = new StringBuilder();
                int ch;
                while ((ch = rd.read()) != -1) {
                    if (ch != '<') continue;
                    tag.setLength(0);
                    while ((ch = rd.read()) != -1 && ch != '>') tag.append((char) ch);
                    String t = tag.toString().toLowerCase(Locale.ROOT);
                    if (t.equals("eor")) {
                        String call = rec.get("call");
                        if (call != null) {
                            all++;
                            int my = cty.dxcc(call);
                            if (my > 0) mine.add(my);
                            String dx = rec.get("dxcc");
                            if (dx != null && !dx.trim().isEmpty() && !dx.trim().equals("0")) {
                                withDx++;
                                int th = Integer.parseInt(dx.trim());
                                theirs.add(th);
                                if (th == my) same++; else diffs.merge(th + "→" + my, 1, Integer::sum);
                            }
                        }
                        rec.clear();
                        continue;
                    }
                    String[] p = t.split(":");
                    if (p.length < 2) continue;
                    int len;
                    try { len = Integer.parseInt(p[1].trim()); } catch (NumberFormatException e) { continue; }
                    char[] v = new char[len];
                    int got = 0;
                    while (got < len) { int r = rd.read(v, got, len - got); if (r < 0) break; got += r; }
                    rec.put(p[0], new String(v, 0, got));
                }
            }
            double pct = withDx == 0 ? 0 : 100.0 * same / withDx;
            List<Map.Entry<String, Integer>> top = new ArrayList<>(diffs.entrySet());
            top.sort((x, y) -> y.getValue() - x.getValue());
            System.out.printf(Locale.ROOT, "  журнал US2YW: %d QSO, з DXCC у журналі %d, збіг %.2f %%; DXCC (за номером): журнал %d, 2.0 %d; часті розбіжності %s%n",
                    all, withDx, pct, theirs.size(), mine.size(), top.subList(0, Math.min(6, top.size())));
            c("DXCC за номером: 2.0 ≤ 340 і збіг із журналом ≥ 99 %", mine.size() <= 340 && pct >= 99.0);
        }
        System.out.println(f == 0 ? "КРАЇНИ/DXCC: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "КРАЇНИ/DXCC: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
