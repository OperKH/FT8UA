package ua.ft8ua.core;

import java.util.ArrayDeque;
import java.util.Locale;

/** Мінімальний JSON-писар (без бібліотек). Винесено з App (K8). */
final class Json {
    final StringBuilder b = new StringBuilder(4096);
    final ArrayDeque<char[]> st = new ArrayDeque<char[]>(); // [дужка закриття, 1 — перший елемент]
    boolean afterKey = false;

    void sep() {
        if (afterKey) { afterKey = false; return; }
        char[] f = st.peek();
        if (f != null) { if (f[1] == 0) b.append(','); f[1] = 0; }
    }
    Json obj() { sep(); b.append('{'); st.push(new char[]{'}', 1}); return this; }
    Json arr() { sep(); b.append('['); st.push(new char[]{']', 1}); return this; }
    Json end() { b.append(st.pop()[0]); return this; }
    Json key(String k) { sep(); b.append(q(k)).append(':'); afterKey = true; return this; }
    Json val(String v) { sep(); b.append(q(v)); return this; }
    Json num(long v) { sep(); b.append(v); return this; }
    Json kv(String k, String v) { return key(k).raw(q(v == null ? "" : v)); }
    Json kv(String k, long v) { return key(k).raw(String.valueOf(v)); }
    Json kv(String k, boolean v) { return key(k).raw(String.valueOf(v)); }
    Json raw(String s) { sep(); b.append(s); return this; }
    static String q(String s) {
        StringBuilder o = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': o.append("\\\""); break;
                case '\\': o.append("\\\\"); break;
                case '\n': o.append("\\n"); break;
                case '\r': o.append("\\r"); break;
                case '\t': o.append("\\t"); break;
                default: if (ch < 0x20) o.append(String.format(Locale.ROOT, "\\u%04x", (int) ch)); else o.append(ch);
            }
        }
        return o.append('"').toString();
    }
    @Override public String toString() { return b.toString(); }
}
