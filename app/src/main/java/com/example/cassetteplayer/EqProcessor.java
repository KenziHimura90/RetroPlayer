package com.example.cassetteplayer;

import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Программный 5-полосный эквалайзер (биквады как в веб-версии: lowshelf, 3 peaking, highshelf; Q=1). Работает над PCM 16 бит. */
@UnstableApi
final class EqProcessor extends BaseAudioProcessor {
    private static final double[] FREQ = {60, 230, 910, 3600, 14000};
    private static final int NB = 5;

    private static final class Coef {
        final double pre;
        final double[][] c;
        Coef(double p, double[][] k) { pre = p; c = k; }
    }

    private volatile int[] gains = new int[NB];
    private volatile boolean flat = true;
    private volatile Coef coef;
    private volatile boolean clear = true;
    private int rate = 44100, ch = 2;
    private double[][][] z = new double[2][NB][2];

    void setGains(int[] g) {
        gains = g.clone();
        boolean f = true;
        for (int v : g) if (v != 0) f = false;
        flat = f;
        coef = null;
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat in) {
        if (in.encoding != C.ENCODING_PCM_16BIT || in.channelCount < 1 || in.channelCount > 8) return AudioFormat.NOT_SET;
        rate = in.sampleRate;
        ch = in.channelCount;
        z = new double[ch][NB][2];
        coef = null;
        return in;
    }

    protected void onFlush() { clear = true; }

    private Coef build() {
        int[] g = gains;
        double fs = rate, mx = 0;
        for (int v : g) mx = Math.max(mx, v);
        double[][] c = new double[NB][];
        for (int b = 0; b < NB; b++) c[b] = biquad(b == 0 ? 0 : b == 4 ? 2 : 1, Math.min(FREQ[b], fs * 0.45), g[b], fs);
        return new Coef(Math.pow(10, -mx * 0.4 / 20), c);
    }

    private static double[] biquad(int type, double f, double db, double fs) {
        double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / fs, cs = Math.cos(w), sn = Math.sin(w);
        double b0, b1, b2, a0, a1, a2;
        if (type == 1) {
            double al = sn / 2;
            b0 = 1 + al * A; b1 = -2 * cs; b2 = 1 - al * A;
            a0 = 1 + al / A; a1 = -2 * cs; a2 = 1 - al / A;
        } else {
            double al = sn / 2 * Math.sqrt(2), be = 2 * Math.sqrt(A) * al;
            if (type == 0) {
                b0 = A * ((A + 1) - (A - 1) * cs + be);
                b1 = 2 * A * ((A - 1) - (A + 1) * cs);
                b2 = A * ((A + 1) - (A - 1) * cs - be);
                a0 = (A + 1) + (A - 1) * cs + be;
                a1 = -2 * ((A - 1) + (A + 1) * cs);
                a2 = (A + 1) + (A - 1) * cs - be;
            } else {
                b0 = A * ((A + 1) + (A - 1) * cs + be);
                b1 = -2 * A * ((A - 1) + (A + 1) * cs);
                b2 = A * ((A + 1) + (A - 1) * cs - be);
                a0 = (A + 1) - (A - 1) * cs + be;
                a1 = 2 * ((A - 1) - (A + 1) * cs);
                a2 = (A + 1) - (A - 1) * cs - be;
            }
        }
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    private static double soft(double x) {
        double a = Math.abs(x);
        if (a <= 0.85) return x;
        double y = 0.85 + 0.15 * Math.tanh((a - 0.85) / 0.15);
        return x < 0 ? -y : y;
    }

    @Override
    public void queueInput(ByteBuffer in) {
        int n = in.remaining();
        if (n == 0) return;
        ByteBuffer out = replaceOutputBuffer(n).order(ByteOrder.nativeOrder());
        if (flat) {
            out.put(in);
            out.flip();
            clear = true;
            return;
        }
        Coef cf = coef;
        if (cf == null) { cf = build(); coef = cf; }
        if (clear) {
            for (double[][] a : z) for (double[] s : a) { s[0] = 0; s[1] = 0; }
            clear = false;
        }
        in.order(ByteOrder.nativeOrder());
        int frames = n / (2 * ch);
        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < ch; c++) {
                double x = in.getShort() / 32768.0 * cf.pre;
                double[][] zc = z[c];
                for (int b = 0; b < NB; b++) {
                    double[] k = cf.c[b];
                    double[] s = zc[b];
                    double y = k[0] * x + s[0];
                    s[0] = k[1] * x - k[3] * y + s[1];
                    s[1] = k[2] * x - k[4] * y;
                    x = y;
                }
                double o = Math.round(soft(x) * 32767.0);
                out.putShort((short) Math.max(-32768, Math.min(32767, o)));
            }
        }
        for (int r = n - frames * 2 * ch; r > 0; r--) out.put(in.get());
        out.flip();
    }
}
