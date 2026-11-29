package ua.ft8ua.desk;

import ua.ft8ua.core.AudioIn;
import ua.ft8ua.core.Station;

import javax.sound.sampled.*;
import java.util.ArrayList;
import java.util.List;

/** Звук Windows (javax.sound, DirectSound/WASAPI): запис → {@link AudioIn}, передача — {@link Station.AudioOut}. */
public final class DeskSound implements Station.AudioOut {
    public static final int[] RATES = {48000, 44100, 12000};

    /**
     * Звуковий сервер, що завис (PipeWire/PulseAudio через ALSA), блокує javax.sound назавжди — уже на переліку пристроїв,
     * і тримає замок класу постачальника, тож висне й кожен наступний виклик. Тому всі звернення до системи — в окремому
     * потоці з тайм-аутом; поки той потік висить, нових не запускаємо (повертаємо «недоступно» одразу).
     */
    static long waitMs = 4000;
    public static final String HUNG = "Запис: звукова система не відповідає — перезапустіть звук (PipeWire/PulseAudio) і виберіть пристрій ще раз";
    private static Thread busy;

    /** Виконати r у потоці з тайм-аутом. false — не встигло (або попередній виклик досі висить). */
    static synchronized boolean call(Runnable r, String name) {
        if (busy != null && busy.isAlive()) return false;
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        busy = t;
        t.start();
        try { t.join(waitMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (t.isAlive()) return false;
        busy = null;
        return true;
    }

    /** Система відповідає (немає звернення, що висить). */
    static synchronized boolean idle() { return busy == null || !busy.isAlive(); }

    /** Назви пристроїв запису (in = true) або відтворення; система не відповідає — порожній список. */
    public static List<String> devices(final boolean in) {
        final List<String> l = new ArrayList<String>();
        boolean ok = call(new Runnable() {
            public void run() {
                List<String> r = list(in);
                synchronized (l) { l.addAll(r); }
            }
        }, "ft8ua-sound-list");
        synchronized (l) { return ok ? new ArrayList<String>(l) : new ArrayList<String>(); }
    }

    static List<String> list(boolean in) {
        List<String> l = new ArrayList<String>();
        Class<?> c = in ? TargetDataLine.class : SourceDataLine.class;
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try { if (AudioSystem.getMixer(mi).isLineSupported(new Line.Info(c))) l.add(mi.getName()); } catch (Throwable ignored) { } // пристрій, що не відповідає, — не в списку
        }
        return l;
    }

    /** 24.11: macOS показує один USB-кодек двома пристроями з однаковою назвою (запис і відтворення) — брати той, що вміє потрібне. */
    static Mixer.Info find(String name, boolean in) {
        if (name == null || name.isEmpty()) return null;
        Line.Info need = new Line.Info(in ? TargetDataLine.class : SourceDataLine.class);
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) try { if (mi.getName().equals(name) && AudioSystem.getMixer(mi).isLineSupported(need)) return mi; } catch (Throwable ignored) { } // пристрій не відповідає — нижче пошук за назвою
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) if (mi.getName().equals(name)) return mi;
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) if (mi.getName().contains(name)) return mi;
        return null;
    }

    private volatile TargetDataLine inLine; // потік запису порівнює зі своєю лінією
    private SourceDataLine outLine;
    private Thread rdThread, wrThread;
    private volatile boolean running;
    private int inRate, outRate = 48000;
    public volatile float volume = 1f;
    public volatile String error = "";
    private AudioIn audioIn;

    /** Відкрити запис (порожня назва — типовий пристрій). Повертає частоту або 0. */
    public synchronized int openIn(String name, AudioIn.Sink sink, AudioIn.Clock clock) {
        closeIn();
        Mixer.Info mi = find(name, true);
        for (int r : RATES) {
            AudioFormat f = new AudioFormat(r, 16, 1, true, false);
            TargetDataLine l = null;
            try {
                l = mi == null ? AudioSystem.getTargetDataLine(f) : AudioSystem.getTargetDataLine(f, mi);
                l.open(f, r / 10 * 2); // буфер 100 мс
                l.start();
                AudioIn ai = new AudioIn(r, sink, clock); // спершу все створити, потім присвоїти: збій не лишає зайнятої лінії
                inLine = l;
                inRate = r;
                audioIn = ai;
                break;
            } catch (Throwable e) {
                error = recErr(e);
                if (l != null) try { l.close(); } catch (Throwable ignored) { }
            }
        }
        if (inLine == null) return 0;
        error = "";
        running = true;
        final TargetDataLine l = inLine;
        final AudioIn ai = audioIn;
        rdThread = new Thread(new Runnable() {
            public void run() {
                byte[] b = new byte[inRate / 50 * 2]; // 20 мс
                short[] s = new short[b.length / 2];
                while (running && inLine == l) { // стара лінія після перевідкриття — потік завершується (не крутиться на закритій)
                    int n = l.read(b, 0, b.length);
                    if (n <= 0) { if (!l.isOpen()) break; try { Thread.sleep(5); } catch (InterruptedException e) { break; } continue; }
                    for (int i = 0; i < n / 2; i++) s[i] = (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8));
                    ai.write(s, 0, n / 2);
                }
            }
        }, "ft8ua-rec");
        rdThread.setPriority(Thread.MAX_PRIORITY);
        rdThread.setDaemon(true);
        rdThread.start();
        return inRate;
    }

    public AudioIn audioIn() { return audioIn; }

    public synchronized void closeIn() {
        running = false;
        if (inLine != null) { try { inLine.stop(); inLine.close(); } catch (Throwable ignored) { } inLine = null; }
    }

    /** 29.11 (правило 10): формат виходу з Опцій → Звук → «Аудіовихід» (як на Android): 16/32 біти, бажана частота (12/24/48 кГц). */
    volatile int outBits = 16, outWant = 48000;
    private volatile int outB = 16;

    /** Відкрити відтворення (порожня назва — типовий). */

    public synchronized boolean openOut(String name) {
        if (outLine != null) { outLine.close(); outLine = null; }
        Mixer.Info mi = find(name, false);
        int[] rates = outWant == 48000 ? new int[]{48000, 44100} : new int[]{outWant, 48000, 44100};
        for (int bits : outBits == 32 ? new int[]{32, 16} : new int[]{16})
        for (int r : rates) {
            AudioFormat f = new AudioFormat(r, bits, 1, true, false);
            try {
                SourceDataLine l = mi == null ? AudioSystem.getSourceDataLine(f) : AudioSystem.getSourceDataLine(f, mi);
                l.open(f, r / 5 * 2);
                outLine = l;
                outRate = r;
                outB = bits;
                return true;
            } catch (Throwable e) { error = "Відтворення: " + e.getMessage(); }
        }
        return false;
    }

    public int rate() { return outRate; }

    public void play(final float[] wave) {
        final SourceDataLine l = outLine;
        if (l == null) return;
        stop();
        final float[] w = audioIn == null ? wave : audioIn.fixTx(wave);
        wrThread = new Thread(new Runnable() {
            public void run() {
                l.start();
                byte[] b = new byte[4096];
                float v = volume;
                int i = 0, bs = outB / 8;
                while (i < w.length && !Thread.currentThread().isInterrupted()) {
                    int n = Math.min(b.length / bs, w.length - i);
                    for (int k = 0; k < n; k++) {
                        float x = Math.max(-1f, Math.min(1f, w[i + k] * v));
                        if (bs == 2) { int s = Math.round(x * 32767f); b[2 * k] = (byte) s; b[2 * k + 1] = (byte) (s >> 8); }
                        else { int s = (int) Math.round(x * 2147483647.0); b[4 * k] = (byte) s; b[4 * k + 1] = (byte) (s >> 8); b[4 * k + 2] = (byte) (s >> 16); b[4 * k + 3] = (byte) (s >> 24); }
                    }
                    l.write(b, 0, n * bs);
                    i += n;
                }
                if (!Thread.currentThread().isInterrupted()) l.drain();
            }
        }, "ft8ua-tx");
        wrThread.setPriority(Thread.MAX_PRIORITY);
        wrThread.setDaemon(true);
        wrThread.start();
    }

    public void stop() {
        Thread t = wrThread;
        if (t != null) { t.interrupt(); wrThread = null; }
        SourceDataLine l = outLine;
        if (l != null) { l.stop(); l.flush(); }
    }

    public void close() { closeIn(); stop(); if (outLine != null) outLine.close(); }
    /** Зрозуміле пояснення замість тексту Java («No line matching interface TargetDataLine…»). */
    static String recErr(Throwable e) {
        String m = String.valueOf(e.getMessage());
        if (m.contains("No line matching") || e instanceof IllegalArgumentException) return "Запис: немає звукового входу — підключіть трансивер або виберіть інший пристрій у «Вхід (прийом)»";
        if (e instanceof javax.sound.sampled.LineUnavailableException) return "Запис: вхід зайнятий іншою програмою (WSJT-X, JTDX?) — закрийте її";
        return "Запис: " + m;
    }
}
