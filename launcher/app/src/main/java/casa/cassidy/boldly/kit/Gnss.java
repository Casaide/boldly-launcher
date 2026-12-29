package casa.cassidy.boldly.kit;

import casa.cassidy.boldly.Problem;

import android.annotation.SuppressLint;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Satellite navigation as an instrument: every satellite the receiver hears (system, signal
 * C/N0, where it is in the sky, whether it is used) and the receiver's own fixes, once a
 * second. Only the GPS provider, so the page sees what the sky gives, not Wi-Fi's guesses.
 * Stops by itself when nobody takes for a while.
 */
final class Gnss {
    private static final String TAG = "Gnss";
    private static final long IDLE_MS = 15_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private LocationManager lm;
    private JSONArray sats = new JSONArray();
    private final List<JSONObject> fixes = new ArrayList<>();
    private long lastTake;

    private final GnssStatus.Callback status = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus s) {
            JSONArray out = new JSONArray();
            try {
                for (int i = 0; i < s.getSatelliteCount(); i++) {
                    JSONObject o = new JSONObject()
                            .put("system", system(s.getConstellationType(i)))
                            .put("svid", s.getSvid(i))
                            .put("cn0", Math.round(s.getCn0DbHz(i) * 10) / 10.0)
                            .put("elevation", Math.round(s.getElevationDegrees(i)))
                            .put("azimuth", Math.round(s.getAzimuthDegrees(i)))
                            .put("used", s.usedInFix(i));
                    if (s.hasCarrierFrequencyHz(i)) o.put("mhz", Math.round(s.getCarrierFrequencyHz(i) / 1e5) / 10.0);
                    out.put(o);
                }
            } catch (JSONException ignored) {
            }
            synchronized (lock) {
                sats = out;
            }
        }
    };

    private final LocationListener fixed = new LocationListener() {
        @Override
        public void onLocationChanged(Location l) {
            try {
                JSONObject o = new JSONObject().put("t", SystemClock.elapsedRealtime())
                        .put("latitude", l.getLatitude()).put("longitude", l.getLongitude())
                        .put("accuracy", Math.round(l.getAccuracy() * 10) / 10.0);
                if (l.hasAltitude()) o.put("altitude", Math.round(l.getAltitude() * 10) / 10.0);
                if (l.hasVerticalAccuracy()) o.put("altitudeAccuracy", Math.round(l.getVerticalAccuracyMeters() * 10) / 10.0);
                if (l.hasSpeed()) o.put("speed", Math.round(l.getSpeed() * 100) / 100.0);
                if (l.hasBearing()) o.put("bearing", Math.round(l.getBearing()));
                synchronized (lock) {
                    fixes.add(o);
                    while (fixes.size() > 120) fixes.remove(0);
                }
            } catch (JSONException ignored) {
            }
        }

        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private static String system(int c) {
        switch (c) {
            case GnssStatus.CONSTELLATION_GPS: return "GPS";
            case GnssStatus.CONSTELLATION_GALILEO: return "Galileo";
            case GnssStatus.CONSTELLATION_GLONASS: return "GLONASS";
            case GnssStatus.CONSTELLATION_BEIDOU: return "BeiDou";
            case GnssStatus.CONSTELLATION_QZSS: return "QZSS";
            case GnssStatus.CONSTELLATION_SBAS: return "SBAS";
            case GnssStatus.CONSTELLATION_IRNSS: return "NavIC";
            default: return "other";
        }
    }

    @SuppressLint("MissingPermission") // Hardware asks first
    JSONObject watch(LocationManager m) throws Exception {
        stop();
        if (!m.isProviderEnabled(LocationManager.GPS_PROVIDER)) throw new Problem("satellite location is off");
        synchronized (lock) {
            lm = m;
            sats = new JSONArray();
            fixes.clear();
            lastTake = SystemClock.elapsedRealtime();
        }
        m.registerGnssStatusCallback(status, main);
        m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, fixed, Looper.getMainLooper());
        main.postDelayed(this::idleCheck, IDLE_MS);
        String hw = null;
        if (android.os.Build.VERSION.SDK_INT >= 30) hw = m.getGnssHardwareModelName();
        return new JSONObject().put("watching", true).put("hardware", hw == null ? JSONObject.NULL : hw);
    }

    /** The satellites heard now, and the fixes since the last take. */
    JSONObject take() throws JSONException {
        JSONArray f = new JSONArray();
        JSONArray s;
        synchronized (lock) {
            lastTake = SystemClock.elapsedRealtime();
            for (JSONObject o : fixes) f.put(o);
            fixes.clear();
            s = sats;
        }
        return new JSONObject().put("now", SystemClock.elapsedRealtime()).put("satellites", s).put("fixes", f).put("watching", lm != null);
    }

    JSONObject stop() throws JSONException {
        LocationManager m;
        synchronized (lock) {
            m = lm;
            lm = null;
        }
        if (m != null) {
            try {
                m.unregisterGnssStatusCallback(status);
                m.removeUpdates(fixed);
            } catch (RuntimeException e) {
                Log.w(TAG, "GNSS watch would not stop", e);
            }
        }
        main.removeCallbacksAndMessages(null);
        return new JSONObject().put("stopped", true);
    }

    private void idleCheck() {
        synchronized (lock) {
            if (lm == null) return;
            if (SystemClock.elapsedRealtime() - lastTake < IDLE_MS) {
                main.postDelayed(this::idleCheck, IDLE_MS);
                return;
            }
        }
        Log.i(TAG, "no takes for a while: GNSS watch stops");
        close();
    }

    void close() {
        try {
            stop();
        } catch (JSONException ignored) {
        }
    }
}
