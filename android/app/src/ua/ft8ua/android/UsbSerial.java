package ua.ft8ua.android;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import ua.ft8ua.core.cat.Cat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CAT через USB-кабель (бібліотека usb-serial-for-android, MIT): CP210x (IC-7300, IC-705), CH340, FTDI, PL2303, CDC.
 * Як 1.0: невідомий VID/PID зі стандартним віртуальним COM (CDC ACM) — теж відкриваємо (саморобні SDR: Маламут, Wolf);
 * пристрій запам'ятовується за VID/PID і номером порту (у CP2105/FT2232 два порти); RTS/DTR скидаються одразу.
 */
public final class UsbSerial implements Cat.Link {
    public static final String ACTION = "ua.ft8ua.USB_PERMISSION";
    private volatile UsbSerialPort port; // пишуть під замком, читають потоки PTT і CAT
    private SerialInputOutputManager io;
    public volatile String error = "";
    /** Порт був відкритий і зник (наводка при поганому КСХ, від'єднаний кабель) — сторожа CAT у ядрі перепідключає. */
    public volatile boolean lost;

    static List<UsbSerialDriver> drivers(UsbManager m) {
        List<UsbSerialDriver> l = new ArrayList<UsbSerialDriver>(UsbSerialProber.getDefaultProber().findAllDrivers(m));
        for (UsbDevice d : m.getDeviceList().values()) {
            boolean known = false;
            for (UsbSerialDriver x : l) if (x.getDevice().equals(d)) known = true;
            if (known) continue;
            boolean comm = false;
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                UsbInterface f = d.getInterface(i);
                if (f.getInterfaceClass() == UsbConstants.USB_CLASS_COMM || f.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) comm = true;
            }
            if (comm) l.add(new CdcAcmSerialDriver(d));
        }
        return l;
    }

    static String name(UsbSerialDriver d, int portNo) {
        UsbDevice u = d.getDevice();
        String pn = u.getProductName() == null ? d.getClass().getSimpleName().replace("SerialDriver", "") : u.getProductName();
        return String.format(Locale.ROOT, "USB: %s [%04X:%04X/%d]", pn, u.getVendorId(), u.getProductId(), portNo);
    }

    /** «USB: назва [VID:PID/порт]» для кожного порту кожного пристрою. */
    public static List<String> ports(Context c) {
        List<String> l = new ArrayList<String>();
        UsbManager m = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (m == null) return l;
        for (UsbSerialDriver d : drivers(m)) for (int i = 0; i < d.getPorts().size(); i++) l.add(name(d, i));
        return l;
    }

    public synchronized boolean open(Context c, String want, int baud, final Cat cat) {
        close();
        UsbManager m = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (m == null || want == null) { error = "USB недоступний"; return false; }
        String key = want.contains("[") ? want.substring(want.lastIndexOf('[')) : want;
        UsbSerialDriver drv = null;
        int pn = 0;
        for (UsbSerialDriver d : drivers(m)) for (int i = 0; i < d.getPorts().size(); i++) if (name(d, i).endsWith(key)) { drv = d; pn = i; }
        if (drv == null) { error = lost ? "Трансивер зник з USB — перевірте кабель, живлення OTG і ферити" : "USB-пристрій не підключено"; return false; } // 28.11: Malamute (UR5GQF) пропадав з шини
        if (!m.hasPermission(drv.getDevice())) {
            PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(ACTION).setPackage(c.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
            m.requestPermission(drv.getDevice(), pi);
            error = "Дозвольте доступ до USB-пристрою у вікні Android";
            return false;
        }
        UsbDeviceConnection conn = m.openDevice(drv.getDevice());
        if (conn == null) { error = "Не вдалося відкрити USB-пристрій"; return false; }
        UsbSerialPort p = null;
        try {
            p = drv.getPorts().get(pn);
            p.open(conn);
            p.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            try { p.setRTS(false); p.setDTR(false); } catch (Exception ignored) { } // не всі адаптери вміють RTS/DTR
            port = p;
            io = new SerialInputOutputManager(p, new SerialInputOutputManager.Listener() {
                public void onNewData(byte[] data) { cat.onData(data); }
                public void onRunError(Exception e) { error = "USB: " + e.getMessage(); lost = true; }
            });
            io.start();
            error = "";
            lost = false;
            return true;
        } catch (Exception e) { // порт відкрився, а далі збій — звільнити інтерфейс, інакше наступне відкриття «Claim failed»
            error = "USB: " + e.getMessage();
            if (io != null) { try { io.stop(); } catch (Exception ignored) { } io = null; }
            if (p != null) try { p.close(); } catch (Exception ignored) { }
            port = null;
            try { conn.close(); } catch (Exception ignored) { }
            return false;
        }
    }

    public void write(byte[] b) {
        UsbSerialPort p = port;
        if (p != null) try { p.write(b, 500); }
        catch (com.hoho.android.usbserial.driver.SerialTimeoutException e) { error = "USB: тайм-аут запису"; } // тимчасова затримка — порт живий, не перепідключати
        catch (Exception e) { error = "USB: " + e.getMessage(); lost = true; }
    }
    public void setRts(boolean on) { UsbSerialPort p = port; if (p != null) try { p.setRTS(on); } catch (Exception e) { error = "USB RTS: " + e.getMessage(); lost = true; } }
    public void setDtr(boolean on) { UsbSerialPort p = port; if (p != null) try { p.setDTR(on); } catch (Exception e) { error = "USB DTR: " + e.getMessage(); lost = true; } }

    public synchronized void close() {
        if (io != null) { try { io.stop(); } catch (Exception ignored) { } io = null; }
        if (port != null) { try { port.setRTS(false); port.setDTR(false); } catch (Exception ignored) { } /* не всі адаптери вміють RTS/DTR */ try { port.close(); } catch (Exception ignored) { } port = null; }
    }
}
