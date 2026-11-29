package ua.ft8ua.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Країна за позивним: довідник AD1C cty.dat (як WSJT-X і 1.0), номери DXCC (ua_cty_adif.txt), українські назви й прапори
 * (ua_countries.txt), області України за позивним. Портативні позивні з «/» — як у 1.0 (KE5I/SV8 → Греція, UA0QNI/3 →
 * Європейська Росія, /P /M /QRP не змінюють країну, /MM /AM — без країни).
 */
public final class Cty {
    public static final class Info {
        public final String name, cont, prefix;
        public final int cq, itu, dxcc;
        public final float lat, lon, gmt;
        Info(String prefix, String name, int cq, int itu, String cont, float lat, float lon, float gmt, int dxcc) {
            this.prefix = prefix; this.name = name; this.cq = cq; this.itu = itu; this.cont = cont; this.lat = lat; this.lon = lon; this.gmt = gmt; this.dxcc = dxcc;
        }
    }

    final HashMap<String, Info> map = new HashMap<String, Info>(65536);
    int maxLen = 0, entities = 0;
    public String version = "";
    final HashMap<String, Integer> adif = new HashMap<String, Integer>();
    final HashMap<Integer, String> adifName = new HashMap<Integer, String>();
    final HashMap<String, String> enToUk = new HashMap<String, String>(), nameToIso = new HashMap<String, String>();

    static final Set<String> WAE = new HashSet<String>(Arrays.asList("Sicily", "African Italy", "Shetland Islands", "Bear Island", "Vienna Intl Ctr", "European Turkey"));
    static final Set<String> MOD = new HashSet<String>(Arrays.asList("P", "M", "QRP", "QRPP", "QRO", "A", "J", "LH", "B", "R", "T", "AG", "SAT", "PM", "LGT", "FF",
            "POTA", "SOTA", "IOTA", "COTA", "MS", "MA"));

    public boolean loaded() { return entities >= 300; }
    public int size() { return map.size(); }

    /** Завантажити: cty.dat (ISO-8859-1), ua_cty_adif.txt і ua_countries.txt (UTF-8); будь-що може бути null. */
    public static Cty load(byte[] ctyDat, byte[] adifTxt, byte[] countries) {
        Cty c = new Cty();
        try {
            if (adifTxt != null) c.loadAdif(lines(adifTxt, StandardCharsets.UTF_8));
            if (countries != null) c.loadCountries(lines(countries, StandardCharsets.UTF_8));
            if (ctyDat != null) c.parse(lines(ctyDat, StandardCharsets.ISO_8859_1));
        } catch (IOException ignored) { } // читання з масиву байтів IOException не дає
        return c;
    }

    /** ua_cty_adif.txt: «назва|номер DXCC»; назва для номера — перша, але не WAE (Сицилія тощо). */
    void loadAdif(List<String> lines) {
        for (String line : lines) {
            int k = line.lastIndexOf('|');
            if (k <= 0) continue;
            try {
                int code = Integer.parseInt(line.substring(k + 1).trim());
                String name = line.substring(0, k).trim();
                adif.put(name, code);
                if (!adifName.containsKey(code) || WAE.contains(adifName.get(code))) adifName.put(code, name);
            } catch (NumberFormatException ignored) { } // рядок без номера — пропустити, як раніше
        }
    }

    /** ua_countries.txt: «англійська|українська|ISO» — українські назви й прапори. */
    void loadCountries(List<String> lines) {
        for (String line : lines) {
            String[] p = line.split("\\|", -1);
            if (p.length < 3) continue;
            enToUk.put(p[0], p[1]);
            if (p[2].length() > 0) { nameToIso.put(p[0], p[2]); nameToIso.put(p[1], p[2]); }
        }
    }

    static List<String> lines(byte[] b, java.nio.charset.Charset cs) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(b), cs));
        List<String> l = new ArrayList<String>();
        String s;
        while ((s = r.readLine()) != null) l.add(s);
        return l;
    }

    static final Pattern CQ = Pattern.compile("\\((\\d+)\\)"), ITU = Pattern.compile("\\[(\\d+)\\]"), CONT = Pattern.compile("\\{([A-Z]{2})\\}");

    /** Поточна країна cty.dat під час розбору: рядок-заголовок «назва: CQ: ITU: конт: шир: дов: GMT: префікс:». */
    static final class Head {
        String name, cont;
        int cq, itu;
        float lat, lon, gmt;
    }

    void parse(List<String> lines) {
        Head h = null;
        StringBuilder al = new StringBuilder();
        for (String line : lines) {
            if (line.length() == 0) continue;
            if (!Character.isWhitespace(line.charAt(0)) && line.indexOf(':') > 0) {
                String[] f = line.split(":");
                if (f.length < 8) continue;
                h = head(f);
                if (h == null) continue;
                entities++;
                al.setLength(0);
                continue;
            }
            if (h == null) continue;
            al.append(line.trim());
            if (!line.trim().endsWith(";")) continue;
            String all = al.toString();
            al.setLength(0);
            aliases(h, all);
        }
    }

    /** Заголовок країни або null — зіпсовані числа (країну пропускаємо до наступного заголовка). */
    static Head head(String[] f) {
        Head h = new Head();
        try {
            h.name = f[0].trim(); h.cq = Integer.parseInt(f[1].trim()); h.itu = Integer.parseInt(f[2].trim()); h.cont = f[3].trim();
            h.lat = Float.parseFloat(f[4].trim()); h.lon = Float.parseFloat(f[5].trim()); h.gmt = Float.parseFloat(f[6].trim());
        } catch (NumberFormatException e) { return null; }
        return h;
    }

    /** Префікси й позивні країни («…,=UR5XYZ(16)[29],UT;»): свої CQ/ITU/континент у дужках перекривають країнні. */
    void aliases(Head h, String all) {
        Integer code = adif.get(h.name);
        for (String tok : all.replace(";", "").split(",")) {
            String t = tok.trim();
            if (t.isEmpty()) continue;
            int tcq = h.cq, titu = h.itu;
            String tc = h.cont;
            Matcher m = CQ.matcher(t); if (m.find()) tcq = Integer.parseInt(m.group(1));
            m = ITU.matcher(t); if (m.find()) titu = Integer.parseInt(m.group(1));
            m = CONT.matcher(t); if (m.find()) tc = m.group(1);
            String key = t.replaceAll("[\\(\\[\\{<~].*$", "").toUpperCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (key.startsWith("=VER")) { if (key.matches("=VER\\d{8}")) version = key.substring(4); continue; } // 27.11: «=VERSION» — не дата (було «cty.dat: SION»)
            if (!key.startsWith("=") && key.length() > maxLen) maxLen = key.length();
            map.put(key, new Info(key, h.name, tcq, titu, tc, h.lat, h.lon, h.gmt, code == null ? 0 : code));
        }
    }

    /** Запис довідника для позивного або null (/MM, сміття, невідомо). */
    public Info find(String call) {
        if (call == null) return null;
        String u = call.replace("<", "").replace(">", "").trim().toUpperCase(Locale.ROOT);
        if (u.length() < 2 || u.equals("...")) return null;
        Info i = map.get("=" + u);
        if (i == null && u.indexOf('/') >= 0) {
            String k = slashKey(u);
            if (k == null) return null;
            i = longest(k);
        }
        if (i == null) i = longest(u);
        return i;
    }

    Info longest(String u) {
        Info i = null;
        for (int n = Math.min(maxLen, u.length()); n >= 1 && i == null; n--) i = map.get(u.substring(0, n));
        return i;
    }

    String slashKey(String u) {
        List<String> parts = new ArrayList<String>();
        for (String p : u.split("/")) {
            if (p.isEmpty()) continue;
            if (p.equals("MM") || p.equals("AM")) return null;
            if (!MOD.contains(p)) parts.add(p);
        }
        if (parts.isEmpty()) return u;
        if (parts.size() == 1) return parts.get(0);
        String a = parts.get(0), b = parts.get(1);
        if (b.length() == 1 && Character.isDigit(b.charAt(0))) {
            if (a.matches("^(K|N|W|A[A-L]|R|U[A-I]).*"))
                for (int k = 0; k < a.length(); k++) if (Character.isDigit(a.charAt(k))) return a.substring(0, k) + b + a.substring(k + 1);
            return a;
        }
        String pre = a.length() <= b.length() ? a : b;
        if (pre.length() <= 4 && !pre.matches("\\d+") && longest(pre) != null) return pre;
        return a;
    }

    /** Країни для фільтра: [DXCC, назва (укр.), прапор, префікси], за назвою; росія і білорусь — не показуються (заблоковані завжди). */
    public List<String[]> countries() {
        TreeMap<Integer, StringBuilder> pre = new TreeMap<Integer, StringBuilder>();
        TreeMap<String, Integer> sortedKeys = new TreeMap<String, Integer>();
        for (Map.Entry<String, Info> e : map.entrySet()) if (!e.getKey().startsWith("=") && e.getValue().dxcc > 0) sortedKeys.put(e.getKey(), e.getValue().dxcc);
        for (Map.Entry<String, Integer> e : sortedKeys.entrySet()) {
            StringBuilder b = pre.get(e.getValue());
            if (b == null) { b = new StringBuilder(); pre.put(e.getValue(), b); }
            if (b.length() < 70) b.append(b.length() > 0 ? ", " : "").append(e.getKey());
            else if (b.charAt(b.length() - 1) != '…') b.append(" …");
        }
        List<String[]> out = new ArrayList<String[]>();
        for (Map.Entry<Integer, StringBuilder> e : pre.entrySet()) {
            String en = adifName.get(e.getKey());
            if (en == null) continue;
            String first = e.getValue().toString().split(",")[0].trim();
            if (Block.isRuBy(first + "1AA")) continue;
            String uk = enToUk.get(en);
            String nm = uk == null ? en : uk;
            out.add(new String[]{String.valueOf(e.getKey()), nm, flag(nm), e.getValue().toString()});
        }
        Collections.sort(out, new Comparator<String[]>() { public int compare(String[] a, String[] b) { return a[1].compareTo(b[1]); } });
        return out;
    }

    /** Номер DXCC (ADIF) або 0. */
    public int dxcc(String call) { Info i = find(call); return i == null ? 0 : i.dxcc; }

    /** Назва країни: українською (якщо є переклад) або як у cty.dat; "" — невідомо. */
    public String country(String call, boolean en) {
        Info i = find(call);
        if (i == null) return "";
        if (en) return i.name;
        String uk = enToUk.get(i.name);
        return uk == null ? i.name : uk;
    }

    /** Прапор-емодзі для назви країни (англ. або укр.), як 1.0. */
    public String flag(String countryName) {
        if (countryName == null) return "";
        String iso = nameToIso.get(countryName.trim());
        if (iso == null) return "";
        if (iso.equals("ENG") || iso.equals("SCT") || iso.equals("WLS") || iso.equals("NIR")) return "🇬🇧";
        if (iso.length() != 2) return "";
        StringBuilder sb = new StringBuilder();
        sb.appendCodePoint(0x1F1E6 + (iso.charAt(0) - 'A'));
        sb.appendCodePoint(0x1F1E6 + (iso.charAt(1) - 'A'));
        return sb.toString();
    }

    // ------------------------------------------------------------ області України

    static final String[] OBLAST = new String[26];
    static {
        String[] m = {"A", "Сумська", "B", "Тернопільська", "C", "Черкаська", "D", "Закарпатська", "E", "Дніпропетровська",
                "F", "Одеська", "G", "Херсонська", "H", "Полтавська", "I", "Донецька", "J", "Крим", "K", "Рівненська",
                "L", "Харківська", "M", "Луганська", "N", "Вінницька", "P", "Волинська", "Q", "Запорізька", "R", "Чернігівська",
                "S", "Івано-Франківська", "T", "Хмельницька", "U", "Київська", "V", "Кіровоградська", "W", "Львівська",
                "X", "Житомирська", "Y", "Чернівецька", "Z", "Миколаївська"};
        for (int i = 0; i < m.length; i += 2) OBLAST[m[i].charAt(0) - 'A'] = m[i + 1];
    }

    static boolean looksLikeCall(String s) {
        boolean d = false, l = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') d = true; else if (ch >= 'A' && ch <= 'Z') l = true; else return false;
        }
        return d && l;
    }

    /** Область за позивним (UR–UZ, EM–EO): перша літера суфікса; null — не визначено. Як 1.0. */
    public static String oblastOf(String call) {
        if (call == null) return null;
        String c = call.toUpperCase(Locale.ROOT).replace("<", "").replace(">", "").trim();
        String base = null;
        for (String p : c.split("/")) if (p.length() >= 4 && looksLikeCall(p)) { base = p; break; }
        if (base == null) return null;
        char a = base.charAt(0), b = base.charAt(1);
        boolean ua = (a == 'U' && b >= 'R' && b <= 'Z') || (a == 'E' && b >= 'M' && b <= 'O');
        if (!ua) return null;
        int d = -1;
        for (int i = 1; i < base.length(); i++) if (base.charAt(i) >= '0' && base.charAt(i) <= '9') { d = i; break; }
        if (d < 0 || d + 1 >= base.length()) return null;
        if (a == 'U' && b == 'U') return base.charAt(d) == '9' ? "Севастополь" : "Крим";
        char s1 = base.charAt(d + 1);
        if (s1 < 'A' || s1 > 'Z') return null;
        if (s1 == 'U') return (b == 'R' || b == 'S') ? "Київська обл." : "Київ";
        String o = OBLAST[s1 - 'A'];
        return o == null ? null : o + " обл.";
    }
}
