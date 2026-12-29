package casa.cassidy.boldly.kit;

import casa.cassidy.boldly.Problem;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;

/**
 * The microphone as an instrument: loudness and a spectrum about 20 times a second, never the
 * sound itself. Each frame of 2048 samples at 48 kHz becomes its level (dBFS), its strongest
 * frequency and 48 bands from 20 Hz to 24 kHz on a log scale. The page drains frames with
 * sound.take; nobody taking for a while stops the microphone.
 */
final class Mic {
    private static final String TAG = "Mic";
    private static final int RATE = 48_000;
    private static final int N = 2048;
    private static final int BANDS = 48;
    private static final int KEEP = 64;
    private static final long IDLE_MS = 15_000;

    private final Object lock = new Object();
    private final ArrayDeque<JSONArray> frames = new ArrayDeque<>();
    private AudioRecord rec;
    private Thread reader;
    private volatile boolean running;
    private long lastTake;

    @SuppressLint("MissingPermission") // Hardware asks first
    JSONObject watch() throws Exception {
        stop();
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, N * 4));
        if (r.getState() != AudioRecord.STATE_INITIALIZED) {
            r.release();
            r = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, N * 4));
        }
        if (r.getState() != AudioRecord.STATE_INITIALIZED) {
            r.release();
            throw new Problem("the microphone would not start");
        }
        synchronized (lock) {
            rec = r;
            frames.clear();
            lastTake = SystemClock.elapsedRealtime();
            running = true;
        }
        r.startRecording();
        final AudioRecord use = r;
        reader = new Thread(() -> read(use), "boldly-mic");
        reader.start();
        return new JSONObject().put("watching", true).put("rate", RATE).put("size", N).put("bands", edges());
    }

    /** Frames since the last take: [t ms, dBFS, peak Hz, band dB...]. */
    JSONObject take() throws JSONException {
        JSONArray out = new JSONArray();
        synchronized (lock) {
            lastTake = SystemClock.elapsedRealtime();
            for (JSONArray f : frames) out.put(f);
            frames.clear();
        }
        return new JSONObject().put("now", SystemClock.elapsedRealtime()).put("frames", out).put("watching", running);
    }

    JSONObject stop() throws JSONException {
        AudioRecord r;
        synchronized (lock) {
            running = false;
            r = rec;
            rec = null;
        }
        if (reader != null) {
            try {
                reader.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            reader = null;
        }
        if (r != null) {
            try {
                r.stop();
            } catch (IllegalStateException ignored) {
            }
            r.release();
        }
        return new JSONObject().put("stopped", true);
    }

    void close() {
        try {
            stop();
        } catch (JSONException ignored) {
        }
    }

    /** Lower edge of each band in Hz, then the top. */
    private static JSONArray edges() throws JSONException {
        JSONArray a = new JSONArray();
        for (int b = 0; b <= BANDS; b++) a.put(Math.round(edge(b)));
        return a;
    }

    private static double edge(int b) {
        return 20 * Math.pow(RATE / 2.0 / 20, (double) b / BANDS);
    }

    private void read(AudioRecord r) {
        short[] buf = new short[N];
        double[] re = new double[N], im = new double[N], win = new double[N];
        for (int i = 0; i < N; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1));
        while (running) {
            int got = 0;
            while (got < N && running) {
                int n = r.read(buf, got, N - got);
                if (n <= 0) {
                    Log.w(TAG, "read " + n);
                    running = false;
                    break;
                }
                got += n;
            }
            if (!running) break;
            double sum = 0;
            for (int i = 0; i < N; i++) {
                double v = buf[i] / 32768.0;
                sum += v * v;
                re[i] = v * win[i];
                im[i] = 0;
            }
            fft(re, im);
            double[] band = new double[BANDS];
            int[] count = new int[BANDS];
            double best = 0;
            int bestBin = 0;
            for (int k = 1; k < N / 2; k++) {
                double p = re[k] * re[k] + im[k] * im[k];
                if (p > best) {
                    best = p;
                    bestBin = k;
                }
                double hz = (double) k * RATE / N;
                int b = (int) Math.floor(Math.log(hz / 20) / Math.log(RATE / 2.0 / 20) * BANDS);
                if (b < 0 || b >= BANDS) continue;
                band[b] = Math.max(band[b], p);
                count[b]++;
            }
            try {
                JSONArray f = new JSONArray().put(SystemClock.elapsedRealtime())
                        .put(round1(10 * Math.log10(sum / N + 1e-12)))
                        .put(Math.round((double) bestBin * RATE / N));
                // Bands narrower than one bin borrow the bin below them, so the low end isn't empty.
                double last = 1e-12;
                for (int b = 0; b < BANDS; b++) {
                    double p = count[b] > 0 ? band[b] : last;
                    last = p;
                    f.put(round1(10 * Math.log10(p / (N / 4.0) / (N / 4.0) + 1e-12)));
                }
                synchronized (lock) {
                    frames.add(f);
                    while (frames.size() > KEEP) frames.removeFirst();
                    if (SystemClock.elapsedRealtime() - lastTake > IDLE_MS) {
                        Log.i(TAG, "no takes for a while: microphone stops");
                        running = false;
                    }
                }
            } catch (JSONException ignored) {
            }
        }
        if (rec == r) {
            new Thread(this::close, "boldly-mic-stop").start();
        }
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** In-place radix-2 FFT. */
    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = a + len / 2;
                    double xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    double t = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = t;
                }
            }
        }
    }
}
