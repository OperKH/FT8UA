package ua.ft8ua.desk;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortDataListener;
import com.fazecast.jSerialComm.SerialPortEvent;
import ua.ft8ua.core.cat.Cat;

import java.util.ArrayList;
import java.util.List;

/** COM-порт Windows (jSerialComm): CAT і PTT через RTS/DTR. Порт ексклюзивний — зайнятий іншою програмою дає зрозуміле повідомлення. */
public final class DeskSerial implements Cat.Link {
    private volatile SerialPort port; // читають потоки PTT, CAT і слухача
    private volatile Cat cat;
    private volatile DeskOmni omni; // 0.1.7: «порт» OmniRig 1/2 — міст до OmniRig замість COM-порту
    private volatile ua.ft8ua.core.cat.Rigctl rigctl; // 0.1.7: «порт» rigctld — TCP до Hamlib rigctld (спільний з Android, ядро)
    public volatile String error = "";
    /** Порт зник (від'єднано / наводка) — сторожа CAT у ядрі перепідключає. */
    public volatile boolean lost;

    /** «COM5 — Silicon Labs CP210x …» */
    public static List<String> ports() { return ports(null); }
    /** rigAddr — «Адреса rigctld» з Опцій: з адресою не за замовчуванням — у списку завжди, інакше — лише якщо rigctld слухає. */
    public static List<String> ports(String rigAddr) {
        List<String> l = new ArrayList<String>();
        for (SerialPort p : SerialPort.getCommPorts()) if (!WinLook.MAC || !p.getSystemPortName().startsWith("tty.")) l.add(p.getSystemPortName() + " — " + p.getPortDescription());
        if (DeskOmni.available()) { l.add("OmniRig 1 — OmniRig, трансивер Rig 1"); l.add("OmniRig 2 — OmniRig, трансивер Rig 2"); }
        if (rigAddr != null && !rigAddr.trim().isEmpty() || ua.ft8ua.core.cat.Rigctl.listening(ua.ft8ua.core.cat.Rigctl.HOST)) l.add(ua.ft8ua.core.cat.Rigctl.portName(rigAddr));
        return l;
    }

    /** Відкрити за назвою (COM5) або описом (запам'ятовуємо пристрій, не лише номер). */
    public synchronized boolean open(String name, int baud, Cat c) {
        close();
        if (name != null && name.startsWith("OmniRig ")) {
            DeskOmni o = new DeskOmni(this);
            error = ""; lost = false;
            if (!o.open(name, c)) return false;
            omni = o;
            return true;
        }
        if (name != null && name.startsWith("rigctld ")) {
            ua.ft8ua.core.cat.Rigctl r = new ua.ft8ua.core.cat.Rigctl();
            error = ""; lost = false;
            if (!r.open(name, c)) { error = r.error; return false; }
            rigctl = r;
            return true;
        }
        SerialPort found = null;
        String sys = name == null ? "" : name.split(" — ")[0].trim();
        for (SerialPort p : SerialPort.getCommPorts()) if (p.getSystemPortName().equalsIgnoreCase(sys)) found = p;
        if (found == null && name != null && name.contains(" — ")) {
            String desc = name.substring(name.indexOf(" — ") + 3);
            for (SerialPort p : SerialPort.getCommPorts()) if (p.getPortDescription().equals(desc)) found = p;
        }
        if (found == null && sys.startsWith("/dev/") && new java.io.File(sys).exists()) found = SerialPort.getCommPort(sys); // 27.11: Linux — власна назва udev (/dev/ttyRIG) чи віртуальний порт
        if (found == null) { error = "Порт " + sys + " не знайдено"; return false; }
        found.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        found.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING, 0, 0);
        if (!found.openPort()) { error = "Порт " + sys + " зайнятий іншою програмою або недоступний"; return false; }
        found.clearRTS(); // одразу після відкриття: не тримати передачу
        found.clearDTR();
        port = found;
        cat = c;
        found.addDataListener(new SerialPortDataListener() {
            public int getListeningEvents() { return SerialPort.LISTENING_EVENT_DATA_RECEIVED | SerialPort.LISTENING_EVENT_PORT_DISCONNECTED; }
            public void serialEvent(SerialPortEvent e) {
                if (e.getEventType() == SerialPort.LISTENING_EVENT_PORT_DISCONNECTED) { lost = true; error = "Порт від'єднано"; return; }
                Cat k = cat; if (k != null && e.getReceivedData() != null) k.onData(e.getReceivedData());
            }
        });
        error = "";
        lost = false;
        return true;
    }

    /** Порт зник або міст rigctld обірвався. */
    public boolean isLost() { ua.ft8ua.core.cat.Rigctl r = rigctl; return lost || r != null && r.lost; }
    /** Помилка порту чи мосту rigctld. */
    public String err() { ua.ft8ua.core.cat.Rigctl r = rigctl; return r != null && !r.error.isEmpty() ? r.error : error; }
    public boolean isOpen() { return omni != null || rigctl != null || port != null && port.isOpen(); }
    /** OmniRig: стан мосту («на зв'язку», «не налаштовано»…); null — звичайний порт. */
    public String omniState() {
        ua.ft8ua.core.cat.Rigctl r = rigctl;
        if (r != null) return !error.isEmpty() ? error : r.status();
        DeskOmni o = omni; return o == null ? null : !error.isEmpty() ? error : o.statusText.isEmpty() ? "OmniRig: запуск…" : o.statusText;
    }

    /** Запис цілої команди: неблокуючий порт може взяти частину — дописуємо решту (до ~0,5 с), обрізана CAT-команда не йде. */
    public void write(byte[] b) {
        DeskOmni o = omni;
        if (o != null) { o.write(b); return; }
        ua.ft8ua.core.cat.Rigctl rc = rigctl;
        if (rc != null) { rc.write(b); return; }
        SerialPort p = port;
        if (p == null) return;
        synchronized (this) {
            int off = 0, idle = 0;
            while (off < b.length) {
                int n = p.writeBytes(b, b.length - off, off);
                if (n < 0) { if (p == port) { lost = true; error = "Порт не відповідає"; } return; } // закритий старий порт — не «втрачено» новий
                if (n == 0) { if (++idle > 250) { error = "Порт не приймає дані"; return; } try { Thread.sleep(2); } catch (InterruptedException e) { return; } }
                else { idle = 0; off += n; }
            }
        }
    }
    public void setRts(boolean on) { SerialPort p = port; if (p != null) { if (on) p.setRTS(); else p.clearRTS(); } }
    public void setDtr(boolean on) { SerialPort p = port; if (p != null) { if (on) p.setDTR(); else p.clearDTR(); } }

    public synchronized void close() {
        if (omni != null) { omni.close(); omni = null; }
        if (rigctl != null) { rigctl.close(); rigctl = null; }
        if (port != null) { try { port.clearRTS(); port.clearDTR(); port.closePort(); } catch (Throwable ignored) { } port = null; }
    }
}
