package casa.cassidy.boldly.kit;

import casa.cassidy.boldly.Problem;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Sonar from the speaker and microphone: a 10 ms chirp from 18 to 22 kHz, too high for most
 * adults to hear, and the microphone listening for its echoes. A matched filter finds each
 * echo; the straight path from speaker to microphone is the zero, so an echo's delay after it
 * is the round trip to whatever reflected it. 4 kHz of chirp gives about 4 cm between echoes.
 * Nothing is kept: the call returns echo strength by distance.
 */
final class Echo {
    private static final int RATE = 48_000;
    private static final double F0 = 18_000, F1 = 22_000;
    private static final int CHIRP = 480; // 10 ms
    private static final int LISTEN = RATE / 10; // 100 ms per ping
    private static final double SOUND = 343.0; // m/s at 20 °C
    private static final double STEP = 0.02; // metres per bin

    private final float[] chirp = new float[CHIRP];

    Echo() {
        for (int i = 0; i < CHIRP; i++) {
            double t = (double) i / RATE, T = (double) CHIRP / RATE;
            double phase = 2 * Math.PI * (F0 * t + (F1 - F0) / (2 * T) * t * t);
            double win = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (CHIRP - 1));
            chirp[i] = (float) (Math.sin(phase) * win);
        }
    }

    /** pings chirps, averaged; echoes out to metres. */
    @SuppressLint("MissingPermission") // Hardware asks first
    JSONObject ping(int pings, double metres) throws Exception {
        int bins = (int) Math.round(metres / STEP);
        double[] sum = new double[bins];
        int heard = 0;
        short[] out = new short[CHIRP + RATE / 50];
        for (int i = 0; i < CHIRP; i++) out[i] = (short) (chirp[i] * 32000);
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, LISTEN * 4));
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, LISTEN * 4));
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            throw new Problem("the microphone would not start");
        }
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(out.length * 2).build();
        double direct = 0;
        try {
            track.write(out, 0, out.length);
            short[] buf = new short[LISTEN];
            rec.startRecording();
            drain(rec, buf, RATE / 20); // let the microphone settle
            for (int p = 0; p < pings; p++) {
                track.stop();
                track.reloadStaticData();
                track.play();
                int got = drain(rec, buf, LISTEN);
                if (got < LISTEN / 2) continue;
                double[] env = envelope(buf, got);
                int zero = 0;
                for (int i = 1; i < Math.min(env.length, RATE / 20); i++) if (env[i] > env[zero]) zero = i;
                if (env[zero] <= 0) continue;
                direct += env[zero];
                for (int b = 0; b < bins; b++) {
                    int from = zero + (int) Math.round(b * STEP * 2 / SOUND * RATE);
                    int to = zero + (int) Math.round((b + 1) * STEP * 2 / SOUND * RATE);
                    double m = 0;
                    for (int i = from; i < to && i < env.length; i++) m = Math.max(m, env[i]);
                    sum[b] += m / env[zero];
                }
                heard++;
                SystemClock.sleep(30); // the room's own ringing dies away
            }
        } finally {
            try {
                rec.stop();
            } catch (IllegalStateException ignored) {
            }
            rec.release();
            track.release();
        }
        if (heard == 0) throw new Exception("heard no chirp: is the sound turned down, or the microphone covered?");
        JSONArray profile = new JSONArray();
        for (int b = 0; b < bins; b++) profile.put(Math.round(sum[b] / heard * 1000) / 1000.0);
        return new JSONObject().put("step", STEP).put("pings", heard).put("profile", profile)
                .put("direct", Math.round(direct / heard * 100) / 100.0)
                .put("chirp", new JSONArray().put(F0).put(F1)).put("rate", RATE);
    }

    private static int drain(AudioRecord rec, short[] buf, int want) {
        int got = 0;
        while (got < want) {
            int n = rec.read(buf, got, want - got);
            if (n <= 0) break;
            got += n;
        }
        return got;
    }

    /** Matched filter (correlation with the chirp), then its magnitude smoothed over a cycle. */
    private double[] envelope(short[] buf, int n) {
        int m = n - CHIRP;
        double[] c = new double[Math.max(0, m)];
        for (int i = 0; i < m; i++) {
            double s = 0;
            for (int k = 0; k < CHIRP; k++) s += buf[i + k] * chirp[k];
            c[i] = Math.abs(s);
        }
        double[] e = new double[c.length];
        for (int i = 0; i < c.length; i++) {
            double best = 0;
            for (int k = Math.max(0, i - 2); k <= Math.min(c.length - 1, i + 2); k++) best = Math.max(best, c[k]);
            e[i] = best;
        }
        return e;
    }
}
