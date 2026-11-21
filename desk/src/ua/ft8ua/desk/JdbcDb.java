package ua.ft8ua.desk;

import ua.ft8ua.core.db.Db;

import java.sql.*;
import java.util.*;

/** Db для Windows і тестів: sqlite-jdbc, кеш підготовлених запитів, транзакції. Одне з'єднання і спільні запити —
 * тому методи synchronized (інакше паралельні потоки ядра дають «SQLite JDBC: inconsistent internal state»); each — порціями. */
public final class JdbcDb implements Db {
    final Connection c;
    final Map<String, PreparedStatement> cache = new HashMap<String, PreparedStatement>();

    public JdbcDb(String file) {
        try { c = DriverManager.getConnection("jdbc:sqlite:" + file); }
        catch (SQLException e) { throw new IllegalStateException(e); }
    }

    PreparedStatement ps(String sql, Object[] a) throws SQLException {
        PreparedStatement p = cache.get(sql);
        if (p == null) { p = c.prepareStatement(sql); cache.put(sql, p); }
        p.clearParameters();
        for (int i = 0; i < a.length; i++) p.setObject(i + 1, a[i]);
        return p;
    }

    public synchronized void exec(String sql, Object... a) {
        try {
            if (sql.trim().toUpperCase(Locale.ROOT).startsWith("PRAGMA")) { try (Statement s = c.createStatement()) { s.execute(sql); } return; }
            ps(sql, a).execute();
        } catch (SQLException e) { throw new IllegalStateException(sql + ": " + e.getMessage(), e); }
    }

    public synchronized List<Object[]> query(String sql, Object... a) {
        final List<Object[]> out = new ArrayList<Object[]>();
        try {
            PreparedStatement p = sql.trim().toUpperCase(Locale.ROOT).startsWith("PRAGMA") ? null : ps(sql, a);
            Statement st = p == null ? c.createStatement() : null;
            try (ResultSet rs = p != null ? p.executeQuery() : st.executeQuery(sql)) {
                int n = rs.getMetaData().getColumnCount();
                while (rs.next()) {
                    Object[] r = new Object[n];
                    for (int i = 0; i < n; i++) {
                        Object o = rs.getObject(i + 1);
                        if (o instanceof Integer) o = ((Integer) o).longValue();
                        r[i] = o;
                    }
                    out.add(r);
                }
            } finally { if (st != null) st.close(); }
        } catch (SQLException e) { throw new IllegalStateException(sql + ": " + e.getMessage(), e); }
        return out;
    }

    /**
     * Потокове читання: свій запит (не зі спільного кешу) і замок лише на порцію з 500 рядків — обробник (напр. вивантаження
     * всього журналу в мережу через повільний сайт) не тримає базу: стан, запис QSO, налаштування йдуть паралельно.
     */
    public void each(String sql, Row row, Object... a) {
        PreparedStatement p = null;
        ResultSet rs = null;
        try {
            int n;
            synchronized (this) {
                p = c.prepareStatement(sql);
                for (int i = 0; i < a.length; i++) p.setObject(i + 1, a[i]);
                rs = p.executeQuery();
                n = rs.getMetaData().getColumnCount();
            }
            boolean more = true;
            List<Object[]> buf = new ArrayList<Object[]>(500);
            while (more) {
                buf.clear();
                synchronized (this) {
                    while (buf.size() < 500 && (more = rs.next())) {
                        Object[] r = new Object[n];
                        for (int i = 0; i < n; i++) {
                            Object o = rs.getObject(i + 1);
                            if (o instanceof Integer) o = ((Integer) o).longValue();
                            r[i] = o;
                        }
                        buf.add(r);
                    }
                }
                for (Object[] r : buf) row.on(r);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(sql + ": " + e.getMessage(), e);
        } finally {
            synchronized (this) {
                try { if (rs != null) rs.close(); } catch (SQLException ignored) { }
                try { if (p != null) p.close(); } catch (SQLException ignored) { }
            }
        }
    }

    public synchronized void tx(Runnable r) {
        try {
            boolean ac = c.getAutoCommit();
            if (!ac) { r.run(); return; } // вкладена
            c.setAutoCommit(false);
            boolean done = false;
            try { r.run(); c.commit(); done = true; }
            finally { // будь-який збій (Error, помилка commit) — відкат: setAutoCommit(true) інакше закомітив би половину
                if (!done) try { c.rollback(); } catch (SQLException ignored) { }
                c.setAutoCommit(true);
            }
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }

    public synchronized void close() {
        for (PreparedStatement p : cache.values()) try { p.close(); } catch (SQLException ignored) { }
        try { c.close(); } catch (SQLException ignored) { }
    }
}
