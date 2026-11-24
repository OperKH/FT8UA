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
    public volatile String error = "";
    /** Порт зник (від'єднано / наводка) — сторожа CAT у ядрі перепідключає. */
    public volatile boolean lost;

    /** «COM5 — Silicon Labs CP210x …» */
    public static List<String> ports() {
        List<String> l = new ArrayList<String>();
        for (SerialPort p : SerialPort.getCommPorts()) if (!WinLook.MAC || !p.getSystemPortName().startsWith("tty.")) l.add(p.getSystemPortName() + " — " + p.getPortDescription());
        return l;
    }

    /** Відкрити за назвою (COM5) або описом (запам'ятовуємо пристрій, не лише номер). */
    public synchronized boolean open(String name, int baud, Cat c) {
        close();
        SerialPort found = null;
        String sys = name == null ? "" : name.split(" — ")[0].trim();
        for (SerialPort p : SerialPort.getCommPorts()) if (p.getSystemPortName().equalsIgnoreCase(sys)) found = p;
        if (found == null && name != null && name.contains(" — ")) {
            String desc = name.substring(name.indexOf(" — ") + 3);
            for (SerialPort p : SerialPort.getCommPorts()) if (p.getPortDescription().equals(desc)) found = p;
        }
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

    public boolean isOpen() { return port != null && port.isOpen(); }

    /** Запис цілої команди: неблокуючий порт може взяти частину — дописуємо решту (до ~0,5 с), обрізана CAT-команда не йде. */
    public void write(byte[] b) {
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
        if (port != null) { try { port.clearRTS(); port.clearDTR(); port.closePort(); } catch (Throwable ignored) { } port = null; }
    }
}
