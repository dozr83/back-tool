package backtool.util;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineUnavailableException;

/**
 * Builds the alarm chime in memory; no audio file is packaged.
 */
public final class AlarmSound {

    private static final int SAMPLE_RATE = 44100;
    private static final double DURATION = 1.6;
    private static final double STRIKE_LENGTH = 0.8;

    private AlarmSound() {
    }

    public static Clip createClip() throws LineUnavailableException {
        byte[] pcm = generatePcm();
        AudioFormat format = new AudioFormat(
                SAMPLE_RATE, 16, 1, true, false);
        Clip clip = AudioSystem.getClip();
        clip.open(format, pcm, 0, pcm.length);
        return clip;
    }

    private static byte[] generatePcm() {
        int frames = (int) (SAMPLE_RATE * DURATION);
        byte[] data = new byte[frames * 2];
        for (int i = 0; i < frames; i++) {
            double t = (double) i / SAMPLE_RATE;
            double value = strike(t, 0.0, 880.0)
                    + strike(t, 0.8, 660.0);
            value = Math.max(-1.0, Math.min(1.0, value * 0.45));
            int sample = (int) (value * 32767);
            data[i * 2] = (byte) (sample & 0xff);
            data[i * 2 + 1] = (byte) ((sample >> 8) & 0xff);
        }
        return data;
    }

    private static double strike(double t, double start, double freq) {
        double dt = t - start;
        if (dt < 0 || dt >= STRIKE_LENGTH) {
            return 0;
        }
        double env = Math.exp(-6.0 * dt);
        return env * (
                Math.sin(2 * Math.PI * freq * dt)
                        + 0.5 * Math.sin(2 * Math.PI * freq * 2 * dt)
                        + 0.25 * Math.sin(2 * Math.PI * freq * 3 * dt));
    }
}
