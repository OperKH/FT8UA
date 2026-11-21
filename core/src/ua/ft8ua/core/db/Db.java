package ua.ft8ua.core.db;

import java.util.List;

/**
 * Мінімальний доступ до SQLite для ядра: Android — android.database.sqlite, Windows/тести — sqlite-jdbc.
 * Рядки — масиви значень (String, Long, Double, byte[] або null) у порядку стовпців запиту.
 */
public interface Db {
    void exec(String sql, Object... args);
    List<Object[]> query(String sql, Object... args);

    /** Назви стовпців таблиці (PRAGMA table_info). */
    default List<String> columns(String table) {
        List<String> l = new java.util.ArrayList<String>();
        for (Object[] r : query("PRAGMA table_info(" + table + ")")) l.add(String.valueOf(r[1]));
        return l;
    }
    /** Потокове читання (рядок за рядком, без накопичення в пам'яті) — для великих журналів. */
    void each(String sql, Row row, Object... args);
    interface Row { void on(Object[] r); }
    /** Виконати в транзакції (усе або нічого). */
    void tx(Runnable r);
    /** Нова база з тієї самої оболонки (для перенесення читаємо іншу — стару). */
    void close();
}
