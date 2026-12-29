package casa.cassidy.boldly.kit;

import casa.cassidy.boldly.Problem;

import android.annotation.SuppressLint;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live streams for a scanner app: chosen sensors at a chosen rate, and the signal of
 * every Bluetooth device around, kept in short buffers that the page drains a few times a
 * second (sensors.take, bluetooth.take). A stream nobody takes from for a while stops by
 * itself, so a page that goes away never leaves the phone listening.
 */
final class Sensors {
    private static final String TAG = "Sensors";
    /** Samples kept per stream between takes: about 5 s at 100 Hz. */
    private static final int KEEP = 512;
    /** A stream stops this long after its last take. */
    private static final long IDLE_MS = 15_000;

    /** The sensors a page may watch, by the names it uses. */
    private static final Map<String, Integer> TYPES = new LinkedHashMap<>();
    private static final Map<String, String> UNITS = new LinkedHashMap<>();
    static {
        add("magnet", Sensor.TYPE_MAGNETIC_FIELD, "µT");
        add("accel", Sensor.TYPE_ACCELEROMETER, "m/s²");
        add("gyro", Sensor.TYPE_GYROSCOPE, "rad/s");
        add("gravity", Sensor.TYPE_GRAVITY, "m/s²");
        add("linear", Sensor.TYPE_LINEAR_ACCELERATION, "m/s²");
        add("rotation", Sensor.TYPE_ROTATION_VECTOR, "");
        add("light", Sensor.TYPE_LIGHT, "lux");
        add("proximity", Sensor.TYPE_PROXIMITY, "cm");
        add("pressure", Sensor.TYPE_PRESSURE, "hPa");
    }

    private static void add(String name, int type, String unit) {
        TYPES.put(name, type);
        UNITS.put(name, unit);
    }

    private static final class Stream {
        final String name;
        final Sensor sensor;
        final ArrayDeque<double[]> samples = new ArrayDeque<>(); // [t ms, values...]
        int accuracy = -1;

        Stream(String name, Sensor sensor) {
            this.name = name;
            this.sensor = sensor;
        }
    }

    private final Object lock = new Object();
    private SensorManager manager;
    private HandlerThread thread;
    private Handler handler;
    private final Map<Integer, Stream> streams = new LinkedHashMap<>();
    private long lastTake;

    private final SensorEventListener listener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            synchronized (lock) {
                Stream s = streams.get(e.sensor.getType());
                if (s == null) return;
                double[] row = new double[e.values.length + 1];
                row[0] = e.timestamp / 1_000_000.0; // ms since boot, as elapsedRealtime
                for (int i = 0; i < e.values.length; i++) row[i + 1] = e.values[i];
                s.samples.addLast(row);
                while (s.samples.size() > KEEP) s.samples.removeFirst();
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
            synchronized (lock) {
                Stream s = streams.get(sensor.getType());
                if (s != null) s.accuracy = accuracy;
            }
        }
    };

    /** Starts the named sensors (comma-separated) at hz, in place of any watched before. */
    JSONObject watch(SensorManager sm, String names, int hz) throws Exception {
        hz = Math.max(1, Math.min(100, hz));
        stopSensors();
        JSONArray watching = new JSONArray(), missing = new JSONArray();
        synchronized (lock) {
            manager = sm;
            thread = new HandlerThread("boldly-sensors");
            thread.start();
            handler = new Handler(thread.getLooper());
            for (String raw : names.split(",")) {
                String name = raw.trim();
                if (name.isEmpty()) continue;
                Integer type = TYPES.get(name);
                if (type == null) throw new IllegalArgumentException("no sensor called " + name);
                Sensor s = sm.getDefaultSensor(type);
                if (s == null) {
                    missing.put(name);
                    continue;
                }
                streams.put(type, new Stream(name, s));
                int fastest = s.getMinDelay() > 0 ? Math.round(1_000_000f / s.getMinDelay()) : 0;
                watching.put(new JSONObject().put("name", name).put("sensor", s.getName()).put("vendor", s.getVendor())
                        .put("unit", UNITS.get(name)).put("range", s.getMaximumRange()).put("resolution", s.getResolution())
                        .put("fastestHz", fastest).put("hz", hz));
            }
            for (Stream st : streams.values()) {
                manager.registerListener(listener, st.sensor, 1_000_000 / hz, handler);
            }
            lastTake = SystemClock.elapsedRealtime();
            handler.postDelayed(this::idleCheck, IDLE_MS);
        }
        Log.i(TAG, "watching " + watching.length() + " sensors at " + hz + " Hz");
        return new JSONObject().put("watching", watching).put("missing", missing).put("now", SystemClock.elapsedRealtime());
    }

    /** Everything each stream heard since the last take. */
    JSONObject take() throws JSONException {
        JSONObject out = new JSONObject();
        synchronized (lock) {
            lastTake = SystemClock.elapsedRealtime();
            for (Stream s : streams.values()) {
                JSONArray rows = new JSONArray();
                for (double[] row : s.samples) {
                    JSONArray r = new JSONArray();
                    r.put(Math.round(row[0]));
                    for (int i = 1; i < row.length; i++) r.put(Math.round(row[i] * 1000) / 1000.0);
                    rows.put(r);
                }
                s.samples.clear();
                out.put(s.name, new JSONObject().put("unit", UNITS.get(s.name)).put("accuracy", s.accuracy).put("samples", rows));
            }
        }
        return new JSONObject().put("now", SystemClock.elapsedRealtime()).put("streams", out);
    }

    JSONObject stop() throws JSONException {
        stopSensors();
        return new JSONObject().put("stopped", true);
    }

    private void stopSensors() {
        synchronized (lock) {
            if (manager != null) manager.unregisterListener(listener);
            streams.clear();
            if (thread != null) thread.quitSafely();
            thread = null;
            handler = null;
        }
    }

    private void idleCheck() {
        synchronized (lock) {
            if (handler == null) return;
            if (SystemClock.elapsedRealtime() - lastTake < IDLE_MS) {
                handler.postDelayed(this::idleCheck, IDLE_MS);
                return;
            }
        }
        Log.i(TAG, "no takes for a while: sensors stop");
        stopSensors();
    }

    // --- Bluetooth signal -------------------------------------------------------------

    private static final class Device {
        String name = "";
        int rssi;
        final List<long[]> samples = new ArrayList<>(); // [t ms, rssi]
    }

    private final Map<String, Device> devices = new LinkedHashMap<>();
    private BluetoothLeScanner scanner;
    private long radioLastTake;
    private final Handler radioIdle = new Handler(android.os.Looper.getMainLooper());

    private final ScanCallback radio = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { heard(r); }
        @Override public void onBatchScanResults(List<ScanResult> rs) { for (ScanResult r : rs) heard(r); }
        @Override public void onScanFailed(int code) { Log.w(TAG, "Bluetooth watch failed: " + code); }
    };

    private void heard(ScanResult r) {
        String addr = r.getDevice().getAddress();
        String name = r.getScanRecord() != null ? r.getScanRecord().getDeviceName() : null;
        synchronized (devices) {
            Device d = devices.get(addr);
            if (d == null) {
                if (devices.size() >= 64) return;
                d = new Device();
                devices.put(addr, d);
            }
            if (name != null && !name.isEmpty()) d.name = name;
            d.rssi = r.getRssi();
            d.samples.add(new long[]{r.getTimestampNanos() / 1_000_000L, r.getRssi()});
            if (d.samples.size() > 64) d.samples.remove(0);
        }
    }

    /** Scans on, as fast as the phone allows, until bluetooth.stop or nobody takes. */
    @SuppressLint("MissingPermission") // Hardware asks first
    JSONObject radioWatch(BluetoothLeScanner s) throws JSONException {
        radioStop();
        synchronized (devices) {
            scanner = s;
            devices.clear();
            radioLastTake = SystemClock.elapsedRealtime();
        }
        ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build();
        s.startScan(null, settings, radio);
        radioIdle.postDelayed(this::radioIdleCheck, IDLE_MS);
        return new JSONObject().put("watching", true).put("now", SystemClock.elapsedRealtime());
    }

    /** Each device heard, strongest first, with its signal readings since the last take. */
    JSONObject radioTake() throws JSONException {
        JSONArray out = new JSONArray();
        synchronized (devices) {
            radioLastTake = SystemClock.elapsedRealtime();
            List<Map.Entry<String, Device>> all = new ArrayList<>(devices.entrySet());
            all.sort((a, b) -> Integer.compare(b.getValue().rssi, a.getValue().rssi));
            for (Map.Entry<String, Device> e : all) {
                Device d = e.getValue();
                JSONArray rows = new JSONArray();
                for (long[] row : d.samples) rows.put(new JSONArray().put(row[0]).put(row[1]));
                d.samples.clear();
                out.put(new JSONObject().put("address", e.getKey()).put("name", d.name).put("rssi", d.rssi).put("samples", rows));
            }
        }
        return new JSONObject().put("now", SystemClock.elapsedRealtime()).put("devices", out).put("watching", scanner != null);
    }

    @SuppressLint("MissingPermission")
    JSONObject radioStop() throws JSONException {
        synchronized (devices) {
            if (scanner != null) {
                try {
                    scanner.stopScan(radio);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Bluetooth watch would not stop", e);
                }
            }
            scanner = null;
        }
        radioIdle.removeCallbacksAndMessages(null);
        return new JSONObject().put("stopped", true);
    }

    private void radioIdleCheck() {
        synchronized (devices) {
            if (scanner == null) return;
            if (SystemClock.elapsedRealtime() - radioLastTake < IDLE_MS) {
                radioIdle.postDelayed(this::radioIdleCheck, IDLE_MS);
                return;
            }
        }
        Log.i(TAG, "no takes for a while: Bluetooth watch stops");
        try {
            radioStop();
        } catch (JSONException ignored) {
        }
    }

    /** The activity is going: everything stops. */
    void close() {
        stopSensors();
        try {
            radioStop();
        } catch (JSONException ignored) {
        }
    }
}
