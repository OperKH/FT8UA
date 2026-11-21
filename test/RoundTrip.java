import ua.ft8ua.core.*;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Етап 1, перевірка «туди й назад»: ядро 2.0 генерує цикл FT8 з кількома станціями й шумом → WAV 12 кГц (int16),
 * який потім розшифровують WSJT-X (ft8wav) і декодер FT8UA. Плюс звірка сигналу на 48 і 44,1 кГц із сигналом 12 кГц.
 * Аргументи: папка_виходу
 */
public class RoundTrip {
    static void writeWav(File f, float[] x, int rate) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + 2 * x.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + 2 * x.length).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
                .put("data".getBytes()).putInt(2 * x.length);
        for (float v : x) b.putShort((short) Math.max(-32767, Math.min(32767, Math.round(v))));
        Files.write(f.toPath(), b.array());
    }

    public static void main(String[] a) throws Exception {
        File out = new File(a[0]);
        out.mkdirs();
        Msg77 m = new Msg77();
        // Набір 1: «чистий» ефір, 8 станцій різних типів, сильні сигнали
        String[] msgs = {"CQ UT3UTX KO50", "K1ABC UT3UTX R-12", "<W9XYZ> PJ4/K1ABC RR73", "TNX 73 GL", "CQ DX UR5ABC KN29",
                "UT3UTX/P K1ABC FN42", "K1ABC RR73; W9XYZ <KH1/KH7Z> -11", "CQ POTA UT3UTX KO50"};
        float[] f0 = {500, 790, 1080, 1370, 1660, 1950, 2240, 2530};
        float[] snr = {-5, -8, -10, -12, -14, -16, -18, -20};
        Random rnd = new Random(1);
        for (int set = 0; set < 3; set++) {
            float[] cyc = new float[15 * 12000];
            double sigPow = 0;
            for (int i = 0; i < msgs.length; i++) {
                Ft8Tx.Prepared p = Ft8Tx.prepare(m, msgs[i]);
                float[] w = Ft8Tx.wave(p.tones, f0[i] + set * 3.1f, 12000);
                // шум: потужність у смузі 2500 Гц; SNR WSJT-X = сигнал / шум у 2500 Гц
                double s = set == 0 ? 1.0 : Math.pow(10, snr[i] / 20.0);
                int start = 6000 + (set * 1200) % 3000; // Δt 0,5…0,8 с
                for (int k = 0; k < w.length && start + k < cyc.length; k++) cyc[start + k] += (float) (s * w[k]);
            }
            // білий шум із дисперсією, за якої в смузі 2500 Гц потужність 1/2 (= потужність синуса амплітуди 1)
            double sigma = Math.sqrt(0.5 * 6000.0 / 2500.0);
            if (set > 0) for (int k = 0; k < cyc.length; k++) cyc[k] += (float) (sigma * rnd.nextGaussian());
            float peak = 0;
            for (float v : cyc) peak = Math.max(peak, Math.abs(v));
            float g = 20000f / peak;
            for (int k = 0; k < cyc.length; k++) cyc[k] *= g;
            writeWav(new File(out, "rt" + set + ".wav"), cyc, 12000);
        }
        // Звірка частот дискретизації: той самий тонний ряд, сигнал 48 кГц у точках 12 кГц і 44,1 кГц (інтерполяція 12 кГц)
        Ft8Tx.Prepared p = Ft8Tx.prepare(m, "CQ UT3UTX KO50");
        float[] w12 = Ft8Tx.wave(p.tones, 1500f, 12000);
        for (int rate : new int[]{48000, 44100, 24000, 8000}) {
            float[] wr = Ft8Tx.wave(p.tones, 1500f, rate);
            double maxd = 0;
            int n = 0;
            for (int i = 0; i < w12.length - 2; i++) {
                double t = i / 12000.0, pos = t * rate;
                int j = (int) Math.floor(pos);
                if (j + 1 >= wr.length) break;
                double fr = pos - j;
                // для 44,1 кГц порівнюємо з інтерполяцією сигналу з більшою частотою — похибка інтерполяції ~ (2πf/rate)²/8
                double v = wr[j] * (1 - fr) + wr[j + 1] * fr;
                maxd = Math.max(maxd, Math.abs(v - w12[i]));
                n++;
            }
            double interp = Math.pow(2 * Math.PI * 1550 / rate, 2) / 8; // межа похибки лінійної інтерполяції
            System.out.printf(Locale.US, "Частота %d Гц: відліків %d (очікувано %d); довідково: відхилення від сигналу 12 кГц %.4f (інтерполяція дає до %.4f; точний збіг із WSJT-X на 48 кГц — у золотому тесті)%n",
                    rate, wr.length, 79 * rate * 4 / 25, maxd, interp);
        }
        System.out.println("WAV записано в " + out);
    }
}
