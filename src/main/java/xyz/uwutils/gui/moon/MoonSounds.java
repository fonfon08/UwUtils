package xyz.uwutils.gui.moon;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Procedural console-inspired UI foley (Nintendo Switch, Xbox, PlayStation, Minimal).
 * Synthesizes crisp 44.1 kHz 16-bit mono PCM buffers once per (theme, kind) and
 * plays asynchronously without blocking the render thread.
 */
public final class MoonSounds {

    public enum SoundTheme {
        SWITCH,
        XBOX,
        PLAYSTATION,
        MINIMAL,
        OFF
    }

    public enum Kind {
        OPEN,
        CLOSE,
        CLICK,
        TOGGLE_ON,
        TOGGLE_OFF,
        TAB,
        EXPAND,
        NOTIFICATION,
        DM
    }

    private static final float SAMPLE_RATE = 44100.0F;
    private static final AudioFormat FORMAT = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "uwutils-ui-sfx");
        t.setDaemon(true);
        return t;
    });

    private static final Map<SoundTheme, Map<Kind, short[]>> CACHE = new EnumMap<>(SoundTheme.class);

    private MoonSounds() {
    }

    public static void play(Kind kind) {
        final SoundTheme theme = MoonScreen.soundThemeProperty.getValue();
        if (theme == null || theme == SoundTheme.OFF || kind == null) {
            return;
        }
        final float volume = Math.max(0.0F, Math.min(1.0F,
                MoonScreen.soundVolumeProperty.getValue().floatValue() / 100.0F));
        if (volume <= 0.01F) {
            return;
        }

        final short[] samples = getOrBuild(theme, kind);
        EXECUTOR.execute(() -> playPcm(samples, volume));
    }

    private static synchronized short[] getOrBuild(SoundTheme theme, Kind kind) {
        Map<Kind, short[]> byKind = CACHE.get(theme);
        if (byKind == null) {
            byKind = new EnumMap<>(Kind.class);
            CACHE.put(theme, byKind);
        }
        short[] cached = byKind.get(kind);
        if (cached == null) {
            cached = synthesize(theme, kind);
            byKind.put(kind, cached);
        }
        return cached;
    }

    private static void playPcm(short[] samples, float volume) {
        SourceDataLine line = null;
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
            if (!AudioSystem.isLineSupported(info)) {
                return;
            }
            line = (SourceDataLine) AudioSystem.getLine(info);
            line.open(FORMAT, Math.max(2048, samples.length * 2));
            line.start();

            byte[] bytes = new byte[samples.length * 2];
            for (int i = 0; i < samples.length; i++) {
                int s = Math.round(samples[i] * volume);
                if (s > 32767) s = 32767;
                else if (s < -32768) s = -32768;
                bytes[i * 2] = (byte) (s & 0xFF);
                bytes[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
            }
            line.write(bytes, 0, bytes.length);
            line.drain();
        } catch (Throwable ignored) {
        } finally {
            if (line != null) {
                try {
                    line.stop();
                    line.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static short[] synthesize(SoundTheme theme, Kind kind) {
        switch (theme) {
            case SWITCH:
                return synthSwitch(kind);
            case XBOX:
                return synthXbox(kind);
            case PLAYSTATION:
                return synthPlayStation(kind);
            case MINIMAL:
            default:
                return synthMinimal(kind);
        }
    }

    private static short[] synthSwitch(Kind kind) {
        switch (kind) {
            case OPEN:
                return mix(tone(880, 1180, 0.055, 0.36, 0.004), delayed(tone(1320, 1480, 0.075, 0.32, 0.003), 0.042));
            case CLOSE:
                return mix(tone(980, 620, 0.055, 0.34, 0.004), delayed(tone(540, 410, 0.065, 0.28, 0.003), 0.038));
            case TOGGLE_ON:
                return mix(woodSnap(0.32), delayed(tone(960, 1340, 0.055, 0.34, 0.003), 0.025));
            case TOGGLE_OFF:
                return mix(woodSnap(0.28), delayed(tone(660, 460, 0.055, 0.28, 0.003), 0.022));
            case DM:
            case NOTIFICATION:
                return mix(tone(1046.5, 1046.5, 0.065, 0.32, 0.003), delayed(tone(1567.98, 1567.98, 0.11, 0.34, 0.004), 0.07));
            case TAB:
                return mix(woodSnap(0.28), tone(1180, 1320, 0.035, 0.25, 0.002));
            case EXPAND:
                return toShort(tone(820, 1040, 0.045, 0.26, 0.003));
            case CLICK:
            default:
                return mix(woodSnap(0.30), tone(1050, 920, 0.030, 0.22, 0.002));
        }
    }

    private static short[] synthXbox(Kind kind) {
        switch (kind) {
            case OPEN:
                return mix(
                        tone(330, 523.25, 0.14, 0.34, 0.012),
                        delayed(tone(659.25, 783.99, 0.15, 0.26, 0.010), 0.045));
            case CLOSE:
                return mix(
                        tone(523.25, 310, 0.13, 0.32, 0.008),
                        delayed(tone(392, 240, 0.12, 0.22, 0.008), 0.035));
            case TOGGLE_ON:
                return mix(tone(440, 659.25, 0.085, 0.32, 0.006), delayed(tone(880, 880, 0.09, 0.22, 0.006), 0.035));
            case TOGGLE_OFF:
                return toShort(tone(520, 340, 0.085, 0.28, 0.006));
            case DM:
            case NOTIFICATION:
                return mix(
                        tone(523.25, 523.25, 0.09, 0.30, 0.005),
                        mixRaw(
                                delayed(tone(659.25, 659.25, 0.09, 0.30, 0.005), 0.075),
                                delayed(tone(1046.5, 1046.5, 0.18, 0.32, 0.006), 0.15)));
            case TAB:
                return toShort(tone(480, 620, 0.065, 0.26, 0.005));
            case EXPAND:
                return toShort(tone(390, 520, 0.065, 0.24, 0.005));
            case CLICK:
            default:
                return mix(tone(440, 440, 0.045, 0.25, 0.004), tone(880, 880, 0.040, 0.14, 0.004));
        }
    }

    private static short[] synthPlayStation(Kind kind) {
        switch (kind) {
            case OPEN:
                return mix(tone(1174.66, 1174.66, 0.16, 0.28, 0.006), delayed(tone(1760.0, 1760.0, 0.20, 0.22, 0.008), 0.04));
            case CLOSE:
                return mix(tone(1318.5, 880.0, 0.14, 0.26, 0.006), tone(659.25, 440.0, 0.14, 0.18, 0.006));
            case TOGGLE_ON:
                return mix(tone(1046.5, 1318.5, 0.09, 0.28, 0.004), tone(1567.98, 1975.5, 0.09, 0.15, 0.004));
            case TOGGLE_OFF:
                return toShort(tone(987.77, 659.25, 0.085, 0.24, 0.004));
            case DM:
            case NOTIFICATION:
                return mix(tone(1318.5, 1318.5, 0.10, 0.26, 0.004), delayed(tone(1975.53, 1975.53, 0.18, 0.26, 0.005), 0.065));
            case TAB:
                return toShort(tone(1180, 1280, 0.045, 0.22, 0.003));
            case EXPAND:
                return toShort(tone(920, 1120, 0.055, 0.22, 0.003));
            case CLICK:
            default:
                return toShort(tone(980, 980, 0.032, 0.22, 0.002));
        }
    }

    private static short[] synthMinimal(Kind kind) {
        switch (kind) {
            case OPEN:
            case TOGGLE_ON:
                return toShort(tone(620, 780, 0.040, 0.22, 0.003));
            case CLOSE:
            case TOGGLE_OFF:
                return toShort(tone(560, 420, 0.040, 0.20, 0.003));
            case DM:
            case NOTIFICATION:
                return mix(tone(740, 740, 0.05, 0.22, 0.003), delayed(tone(987, 987, 0.08, 0.22, 0.003), 0.06));
            default:
                return toShort(tone(640, 580, 0.025, 0.18, 0.002));
        }
    }

    private static double[] tone(double f0, double f1, double seconds, double amp, double attackSec) {
        int n = Math.max(1, (int) Math.round(seconds * SAMPLE_RATE));
        double[] out = new double[n];
        double phase = 0.0D;
        for (int i = 0; i < n; i++) {
            double t = i / (double) n;
            double freq = f0 + (f1 - f0) * t;
            phase += 2.0D * Math.PI * freq / SAMPLE_RATE;
            double timeSec = i / SAMPLE_RATE;
            double attack = timeSec < attackSec ? (timeSec / attackSec) : 1.0D;
            double decay = Math.pow(1.0D - t, 1.8D);
            out[i] = Math.sin(phase) * amp * attack * decay;
        }
        return out;
    }

    private static double[] woodSnap(double amp) {
        int n = (int) (0.014 * SAMPLE_RATE);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) n;
            double env = Math.pow(1.0D - t, 3.0D);
            double body = Math.sin(2.0D * Math.PI * (1450.0D - 700.0D * t) * (i / SAMPLE_RATE));
            out[i] = body * amp * env;
        }
        return out;
    }

    private static double[] delayed(double[] src, double delaySec) {
        int offset = (int) Math.round(delaySec * SAMPLE_RATE);
        double[] out = new double[offset + src.length];
        System.arraycopy(src, 0, out, offset, src.length);
        return out;
    }

    private static double[] mixRaw(double[] a, double[] b) {
        int n = Math.max(a.length, b.length);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = (i < a.length ? a[i] : 0.0D) + (i < b.length ? b[i] : 0.0D);
        }
        return out;
    }

    private static short[] mix(double[] a, double[] b) {
        int n = Math.max(a.length, b.length);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double v = (i < a.length ? a[i] : 0.0D) + (i < b.length ? b[i] : 0.0D);
            if (v > 0.98D) v = 0.98D;
            else if (v < -0.98D) v = -0.98D;
            out[i] = (short) (v * 32767.0D);
        }
        return out;
    }

    private static short[] toShort(double[] src) {
        short[] out = new short[src.length];
        for (int i = 0; i < src.length; i++) {
            double v = Math.max(-0.98D, Math.min(0.98D, src[i]));
            out[i] = (short) (v * 32767.0D);
        }
        return out;
    }
}
