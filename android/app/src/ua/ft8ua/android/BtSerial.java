package ua.ft8ua.android;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import ua.ft8ua.core.cat.Cat;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** CAT через Bluetooth (профіль послідовного порту SPP): трансивери й адаптери з Bluetooth. RTS/DTR немає — PTT лише CAT або VOX. */
public final class BtSerial implements Cat.Link {
    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private volatile BluetoothSocket sock;
    private volatile OutputStream out;
    private volatile Thread reader;
    public volatile String error = "";
    /** З'єднання було і обірвалося (не нашим close) — сторожа CAT у ядрі перепідключає. */
    public volatile boolean lost;

    BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** Спарені пристрої: «BT: назва (MAC)». */
    public List<String> bonded(Context c) {
        List<String> l = new ArrayList<String>();
        try {
            BluetoothAdapter a = adapter(c);
            if (a != null) for (BluetoothDevice d : a.getBondedDevices()) l.add("BT: " + d.getName() + " (" + d.getAddress() + ")");
        } catch (SecurityException e) { error = "Немає дозволу Bluetooth"; }
        return l;
    }

    public synchronized boolean open(Context c, String nameMac, final Cat cat) {
        close();
        try {
            String mac = nameMac.contains("(") ? nameMac.substring(nameMac.lastIndexOf('(') + 1, nameMac.lastIndexOf(')')) : nameMac;
            BluetoothAdapter a = adapter(c);
            if (a == null) { error = "Bluetooth недоступний"; return false; }
            BluetoothDevice d = a.getRemoteDevice(mac);
            try { a.cancelDiscovery(); } catch (Exception ignored) { } // пошук пристроїв заважає SPP
            final BluetoothSocket s = d.createRfcommSocketToServiceRecord(SPP);
            final InputStream in;
            try { s.connect(); out = s.getOutputStream(); in = s.getInputStream(); }
            catch (Exception e) { try { s.close(); } catch (Exception ignored) { } out = null; throw e; } // без витоку сокета при невдалому підключенні
            sock = s;
            reader = new Thread(new Runnable() {
                public void run() {
                    byte[] b = new byte[256];
                    try {
                        int n;
                        while ((n = in.read(b)) > 0) { byte[] x = new byte[n]; System.arraycopy(b, 0, x, 0, n); cat.onData(x); }
                    } catch (Exception e) { ua.ft8ua.core.Report.err("Bluetooth: читання CAT", e); }
                    if (sock == s) { lost = true; if (error.isEmpty()) error = "Bluetooth: з'єднання обірвалося"; }
                }
            }, "ft8ua-bt");
            reader.setDaemon(true);
            reader.start();
            error = "";
            lost = false;
            return true;
        } catch (SecurityException e) {
            error = "Немає дозволу Bluetooth";
        } catch (Exception e) {
            error = "Bluetooth: " + e.getMessage();
        }
        return false;
    }

    private final Object wlock = new Object();
    public void write(byte[] b) { OutputStream o = out; if (o != null) try { synchronized (wlock) { o.write(b); o.flush(); } } catch (Exception e) { error = "Bluetooth: " + e.getMessage(); lost = true; } }
    public void setRts(boolean on) { }
    public void setDtr(boolean on) { }

    public synchronized void close() {
        BluetoothSocket s = sock;
        sock = null; out = null; // спершу null: обрив читання після нашого close — не «втрата»
        if (s != null) try { s.close(); } catch (Exception ignored) { }
    }
}
