package casa.cassidy.boldly.kit

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.StatFs
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Verb
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

// This phone's hardware as Boldly verbs (the phone plugin's manifests): wifi,
// bluetooth, nfc, speech, location, sensors, sound, screen, phone. Names,
// params and results match the shared manifests, so routines and examples
// run here unchanged. The live streams are Sensors, Mic, Gnss and Echo.
// torch.* and battery.get are the launcher's own (Abilities.kt), in the
// same shape.
internal class Hardware(private val context: Context, private val front: Front) {
    private val streams = Sensors()
    private val mic = Mic()
    private val gnss = Gnss()
    private val echo = Echo()

    private inline fun <reified T> svc(): T? = context.getSystemService(T::class.java)

    val verbs: List<Verb> = listOf(
        // ---- The phone itself ----
        Verb("phone.notify", "Notify", "act", "bell", "A notification on this phone; tapping it opens Boldly",
            mapOf("title" to "string & =~\"^.{1,80}$\"", "text?" to "string & =~\"^.{0,400}$\"", "open?" to "string & =~\"^/[^\\\\s]{0,200}$\""),
            would = { "Show the notification \"${it.optString("title")}\"" }) { notify(it) },
        Verb("phone.vibrate", "Vibrate", "act", "vibrate", "Buzzes the phone", mapOf("ms?" to "int & >=10 & <=5000 | *200"),
            would = { "Buzz the phone" }) { vibrate(it.optInt("ms", 200)) },
        Verb("phone.about", "About this phone", "read", "phone", "Model, Android, storage, memory, network, time since it started") {
            JSONObject().put("about", about())
        },
        // ---- Wi-Fi ----
        Verb("wifi.scan", "Wi-Fi around", "read", "wifi", "The Wi-Fi networks this phone can see, with their signal",
            mapOf("seconds?" to "int & >=1 & <=10 | *5")) { JSONObject().put("networks", wifiScan(it.optInt("seconds", 5))) },
        Verb("wifi.link", "This Wi-Fi", "read", "wifi", "The network this phone is joined to: signal, channel, speed") {
            JSONObject().put("link", wifiLink())
        },
        // ---- Bluetooth ----
        Verb("bluetooth.scan", "Bluetooth around", "read", "bluetooth", "Bluetooth devices near this phone, strongest first",
            mapOf("seconds?" to "int & >=1 & <=10 | *5")) { JSONObject().put("devices", bluetoothScan(it.optInt("seconds", 5))) },
        Verb("bluetooth.watch", "Watch Bluetooth", "read", "bluetooth", "Starts a live Bluetooth scan for instruments") { streams.radioWatch(bluetoothWatchReady()) },
        Verb("bluetooth.take", "Bluetooth since", "read", "bluetooth", "Signal samples heard since the last take") { streams.radioTake() },
        Verb("bluetooth.stop", "Stop watching Bluetooth", "read", "bluetooth", "Ends the live scan") { streams.radioStop() },
        // Nearest three (radio.scan) answers from Bluetooth on a phone, in the radio shape.
        Verb("radio.scan", "Radios around", "read", "bluetooth", "Radios near this phone, with their signal") {
            JSONObject().put("devices", bluetoothScan(5))
        },
        // ---- NFC ----
        Verb("nfc.read", "Read a tag", "read", "nfc", "Waits for an NFC tag held to the phone",
            mapOf("seconds?" to "int & >=3 & <=25 | *20")) { JSONObject().put("tag", nfcRead(it.optInt("seconds", 20))) },
        // ---- Speech ----
        Verb("speech.listen", "Listen", "read", "mic", "Hears one sentence",
            mapOf("language?" to "string & =~\"^[a-z]{2}(-[A-Z]{2})?$\"")) { JSONObject().put("utterance", listen(it.optString("language"))) },
        Verb("speech.say", "Say", "act", "speak", "Says something aloud with the phone's voice",
            mapOf("text" to "string & =~\"^.{1,400}$\"", "language?" to "string & =~\"^[a-z]{2}(-[A-Z]{2})?$\""),
            would = { "Say \"${it.optString("text")}\"" }) { say(it.optString("text"), it.optString("language")) },
        // ---- Location ----
        Verb("location.get", "Where am I", "read", "place", "Where this phone is",
            mapOf("precise?" to "bool | *true", "seconds?" to "int & >=1 & <=20 | *10")) {
            JSONObject().put("place", locate(it.optBoolean("precise", true), it.optInt("seconds", 10)))
        },
        Verb("location.watch", "Watch satellites", "read", "place", "Starts listening to satellites for instruments") { gnss.watch(gnssReady()) },
        Verb("location.take", "Satellites since", "read", "place", "Satellites and fixes since the last take") { gnss.take() },
        Verb("location.stop", "Stop satellites", "read", "place", "Ends the satellite watch") { gnss.stop() },
        // ---- Sensors ----
        Verb("sensors.list", "Sensors", "read", "sensor", "Every sensor this phone has") { JSONObject().put("sensors", sensorList()) },
        Verb("sensors.read", "Sensor readings", "read", "sensor", "Light, pressure, temperature, humidity, nearness, steps, which way up",
            mapOf("seconds?" to "int & >=1 & <=5 | *2")) {
            // The light level is also at the top, as a number, for routines: $s.light
            val r = sensorsRead(it.optInt("seconds", 2))
            JSONObject().put("readings", r).apply {
                (0 until r.length()).map { i -> r.getJSONObject(i) }.firstOrNull { o -> o.optString("id") == "android.sensor.light" }?.let { o -> put("light", o.optString("value").toDoubleOrNull() ?: 0.0) }
            }
        },
        Verb("sensors.watch", "Watch sensors", "read", "sensor", "Starts live sensor streams for instruments",
            mapOf("sensors" to "string & =~\"^[a-z,]+$\"", "hz?" to "int & >=1 & <=100 | *25")) {
            streams.watch(sensorsReady(), it.optString("sensors"), it.optInt("hz", 25))
        },
        Verb("sensors.take", "Sensors since", "read", "sensor", "Samples since the last take") { streams.take() },
        Verb("sensors.stop", "Stop sensors", "read", "sensor", "Ends the sensor streams") { streams.stop() },
        // ---- Sound ----
        Verb("sound.get", "Sound", "read", "sound", "Ringer mode, each volume, Do Not Disturb") { JSONObject().put("sound", sound()) },
        Verb("sound.mode", "Ringer", "act", "sound", "Normal, vibrate or silent",
            mapOf("mode" to "\"normal\" | \"vibrate\" | \"silent\""), would = { "Set the ringer to ${it.optString("mode")}" }) {
            JSONObject().put("sound", soundMode(it.optString("mode")))
        },
        Verb("sound.volume", "Volume", "act", "volume", "Sets one volume, in percent",
            mapOf("stream" to "\"media\" | \"ring\" | \"alarm\" | \"notification\" | \"call\"", "level" to "int & >=0 & <=100"),
            would = { "Set the ${it.optString("stream")} volume to ${it.optInt("level")}%" }) {
            JSONObject().put("sound", soundVolume(it.optString("stream"), it.optInt("level")))
        },
        Verb("sound.watch", "Listen to the room", "read", "mic", "Loudness, pitch and bands from the microphone, never the sound itself") {
            front.need("the microphone", Manifest.permission.RECORD_AUDIO); mic.watch()
        },
        Verb("sound.take", "Room since", "read", "mic", "Loudness frames since the last take") { mic.take() },
        Verb("sound.stop", "Stop listening", "read", "mic", "Ends the room listening") { mic.stop() },
        Verb("sound.echo", "Sonar", "read", "mic", "Chirps and times the echoes, by distance",
            mapOf("pings?" to "int & >=1 & <=10 | *5", "metres?" to "number & >=0.5 & <=8 | *5")) {
            front.need("the microphone", Manifest.permission.RECORD_AUDIO); echo.ping(it.optInt("pings", 5), it.optDouble("metres", 5.0))
        },
        // ---- Screen ----
        Verb("screen.get", "Screen", "read", "screen", "Whether Boldly keeps the screen awake, and how bright") { JSONObject().put("screen", front.onMain { screen() }) },
        Verb("screen.awake", "Keep awake", "act", "screen", "Keeps the screen on while Boldly shows", mapOf("on?" to "bool | *true"),
            would = { if (it.optBoolean("on", true)) "Keep the screen awake" else "Let the screen sleep" }) {
            JSONObject().put("screen", screenAwake(it.optBoolean("on", true)))
        },
        Verb("screen.brightness", "Brightness", "act", "screen", "Screen brightness while Boldly shows; leave level out for the phone's own",
            mapOf("level?" to "int & >=0 & <=100"), would = { if (it.has("level")) "Set brightness to ${it.optInt("level")}%" else "Give brightness back to the phone" }) {
            JSONObject().put("screen", screenBrightness(if (it.has("level")) it.optInt("level") else -1))
        },
    )

    // ---- The phone itself -------------------------------------------------------

    private val channel = "boldly-routines"
    @Volatile private var notificationId = 1

    private fun notify(p: JSONObject): JSONObject {
        if (Build.VERSION.SDK_INT >= 33) front.need("notifications", Manifest.permission.POST_NOTIFICATIONS)
        val nm = svc<NotificationManager>()!!
        if (!nm.areNotificationsEnabled()) throw Problem("Notifications are off for Boldly")
        nm.createNotificationChannel(NotificationChannel(channel, "Your routines", NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        p.optString("open").takeIf { it.isNotEmpty() }?.let { open.putExtra("casa.cassidy.boldly.OPEN", it) }
        val id = synchronized(this) { notificationId++ }
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(id, Notification.Builder(context, channel)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(p.optString("title"))
            .setContentText(p.optString("text"))
            .setStyle(Notification.BigTextStyle().bigText(p.optString("text")))
            .setContentIntent(tap).setAutoCancel(true).build())
        return JSONObject().put("id", id)
    }

    private fun vibrate(ms: Int): JSONObject {
        val v = svc<Vibrator>()
        if (v == null || !v.hasVibrator()) throw Problem("This phone has no vibration motor")
        v.vibrate(VibrationEffect.createOneShot(ms.coerceIn(10, 5000).toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        return JSONObject()
    }

    private fun about(): JSONObject {
        val facts = JSONArray()
        fun fact(label: String, value: String?) { if (!value.isNullOrEmpty()) facts.put(JSONObject().put("label", label).put("value", value)) }
        fact("Model", "${Build.MANUFACTURER} ${Build.MODEL}")
        fact("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val fs = StatFs(Environment.getDataDirectory().path)
        fact("Storage", "${bytes(fs.availableBytes)} free of ${bytes(fs.totalBytes)}")
        svc<ActivityManager>()?.let { am -> val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi); fact("Memory", "${bytes(mi.availMem)} free of ${bytes(mi.totalMem)}") }
        fact("Network", network())
        val dm = context.resources.displayMetrics
        fact("Screen", "${dm.widthPixels} x ${dm.heightPixels} px, ${dm.densityDpi} dpi")
        fact("Up for", uptime(SystemClock.elapsedRealtime()))
        val pm = context.packageManager
        fact("Has", listOfNotNull(
            "torch".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) },
            "NFC".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_NFC) },
            "GPS".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS) },
            "fingerprint".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) },
            "mobile".takeIf { pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) },
            "UWB".takeIf { pm.hasSystemFeature("android.hardware.uwb") },
        ).joinToString(", "))
        return JSONObject().put("id", "about").put("model", "${Build.MANUFACTURER} ${Build.MODEL}").put("android", Build.VERSION.RELEASE).put("facts", facts)
    }

    private fun network(): String {
        val cm = svc<ConnectivityManager>()
        val c = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return "none"
        val on = listOfNotNull(
            "Wi-Fi".takeIf { c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) },
            "mobile".takeIf { c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) },
            "Ethernet".takeIf { c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) },
            "VPN".takeIf { c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) },
        ).ifEmpty { listOf("other") }
        return on.joinToString(" + ") + if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) ", metered" else ""
    }

    // ---- Wi-Fi ------------------------------------------------------------------

    private fun locationOn() = svc<LocationManager>()?.isLocationEnabled == true

    private fun wifiReady(): WifiManager {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: throw Problem("This phone has no Wi-Fi")
        if (!wm.isWifiEnabled && !wm.isScanAlwaysAvailable) throw Problem("Wi-Fi is off")
        if (!locationOn()) throw Problem("Location is off, and Wi-Fi scans need it")
        return wm
    }

    @Suppress("DEPRECATION") // startScan: still the only way to ask for fresh results
    private fun wifiScan(seconds: Int): JSONArray {
        if (Build.VERSION.SDK_INT >= 33) front.need("Wi-Fi scans", Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        else front.need("Wi-Fi scans", Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!front.granted(Manifest.permission.ACCESS_FINE_LOCATION)) throw Problem("Wi-Fi scans need precise location. Allow it for Boldly in Android's settings.")
        val wm = wifiReady()
        val done = CountDownLatch(1)
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = done.countDown() }
        context.registerReceiver(r, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), Context.RECEIVER_NOT_EXPORTED.takeIf { Build.VERSION.SDK_INT >= 33 } ?: 0)
        try {
            // Android refuses when asked too often (4 scans in 2 minutes): the last results then.
            if (wm.startScan()) done.await(seconds * 1000L, TimeUnit.MILLISECONDS)
        } finally { context.unregisterReceiver(r) }
        val out = JSONArray()
        wm.scanResults.forEach { s ->
            out.put(JSONObject().put("id", s.BSSID).put("ssid", s.SSID ?: "").put("bssid", s.BSSID).put("rssi", s.level)
                .put("frequency", s.frequency).put("channel", channel(s.frequency)).put("security", security(s.capabilities))
                .put("width", width(s.channelWidth)).put("rtt", s.is80211mcResponder))
        }
        return out
    }

    @Suppress("DEPRECATION") // getConnectionInfo: still the plain way to read the link
    private fun wifiLink(): JSONObject {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: throw Problem("This phone has no Wi-Fi")
        val w = wm.connectionInfo
        if (w == null || (w.networkId == -1 && w.rssi <= -127)) throw Problem("Not joined to a Wi-Fi network")
        val ssid = (w.ssid ?: "").removeSurrounding("\"").let { if (it == "<unknown ssid>") "" else it }
        return JSONObject().put("ssid", ssid).put("bssid", w.bssid ?: "").put("rssi", w.rssi).put("frequency", w.frequency)
            .put("channel", channel(w.frequency)).put("mbps", w.linkSpeed).put("t", SystemClock.elapsedRealtime())
    }

    // ---- Bluetooth --------------------------------------------------------------

    private fun bluetoothPerms() = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun bluetoothReady(): BluetoothLeScanner {
        val a = svc<BluetoothManager>()?.adapter
        if (a == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) throw Problem("This phone has no Bluetooth LE")
        if (!a.isEnabled) throw Problem("Bluetooth is off. Switch it on, then try again.")
        if (Build.VERSION.SDK_INT < 31 && !locationOn()) throw Problem("Location is off, and Bluetooth scans need it")
        return a.bluetoothLeScanner ?: throw Problem("Bluetooth isn't ready")
    }

    private fun bluetoothWatchReady(): BluetoothLeScanner {
        front.need("Bluetooth scans", *bluetoothPerms())
        if (!bluetoothPerms().all(front::granted)) throw Problem("Boldly may not scan for Bluetooth. Allow Nearby devices for Boldly in Android's settings.")
        return bluetoothReady()
    }

    @android.annotation.SuppressLint("MissingPermission") // asked for first
    private fun bluetoothScan(seconds: Int): JSONArray {
        val scanner = bluetoothWatchReady()
        val seen = LinkedHashMap<String, JSONObject>()
        val failed = AtomicReference<String>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) = add(r)
            override fun onBatchScanResults(rs: MutableList<ScanResult>) = rs.forEach(::add)
            override fun onScanFailed(code: Int) = failed.set("The Bluetooth scan failed ($code)")
            fun add(r: ScanResult) = synchronized(seen) {
                val addr = r.device.address
                val name = r.scanRecord?.deviceName
                val was = seen[addr]
                if (was == null) seen[addr] = JSONObject().put("id", addr).put("address", addr).put("name", name ?: "").put("rssi", r.rssi)
                else {
                    was.put("rssi", maxOf(was.getInt("rssi"), r.rssi))
                    if (name != null && was.optString("name").isEmpty()) was.put("name", name)
                }
            }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        try { Thread.sleep(seconds * 1000L) } finally { scanner.stopScan(cb) }
        failed.get()?.let { throw Problem(it) }
        return JSONArray(synchronized(seen) { seen.values.sortedByDescending { it.optInt("rssi") } })
    }

    // ---- NFC --------------------------------------------------------------------

    private fun nfcRead(seconds: Int): JSONObject {
        val a = NfcAdapter.getDefaultAdapter(context) ?: throw Problem("This phone has no NFC")
        if (!a.isEnabled) throw Problem("NFC is off")
        val act = front.shown("Reading a tag")
        val got = AtomicReference<Tag>()
        val done = CountDownLatch(1)
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
        front.main.post { a.enableReaderMode(act, { t -> got.set(t); done.countDown() }, flags, null) }
        try {
            if (!done.await(seconds * 1000L, TimeUnit.MILLISECONDS)) throw Problem("No tag was held to the phone in time")
        } finally { front.main.post { runCatching { a.disableReaderMode(act) } } }
        val tag = got.get()
        val records = JSONArray()
        Ndef.get(tag)?.cachedNdefMessage?.records?.forEach { records.put(record(it)) }
        return JSONObject().put("id", hex(tag.id)).put("tech", tag.techList.joinToString(", ") { it.substringAfterLast('.') }).put("records", records)
    }

    private fun record(r: NdefRecord): JSONObject {
        r.toUri()?.let { return JSONObject().put("label", "Link").put("value", it.toString()) }
        val mime = r.toMimeType()
        val p = r.payload
        if (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) && p.isNotEmpty()) {
            val lang = p[0].toInt() and 0x3f
            val cs = if ((p[0].toInt() and 0x80) != 0) Charsets.UTF_16 else Charsets.UTF_8
            return JSONObject().put("label", "Text").put("value", String(p, 1 + lang, p.size - 1 - lang, cs))
        }
        if (mime != null && mime.startsWith("text/")) return JSONObject().put("label", mime).put("value", String(p, Charsets.UTF_8))
        return JSONObject().put("label", mime ?: "Data").put("value", hex(p))
    }

    // ---- Speech -----------------------------------------------------------------

    private fun listen(language: String): JSONObject {
        front.need("the microphone", Manifest.permission.RECORD_AUDIO)
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return listenWith(language, true)
            throw Problem("This phone has no speech recogniser. Your keyboard's voice typing works instead.")
        }
        return try { listenWith(language, false) } catch (r: Refused) {
            if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) listenWith(language, true)
            else throw Problem("The phone's speech service may not use the microphone. Allow it in Android's settings.")
        }
    }

    private class Refused : Exception()

    private fun listenWith(language: String, onDevice: Boolean): JSONObject {
        val heard = AtomicReference<JSONObject>()
        val failed = AtomicReference<String>()
        var refused = false
        val rec = AtomicReference<SpeechRecognizer>()
        val done = CountDownLatch(1)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (language.isNotEmpty()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        front.main.post {
            val r = if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
            rec.set(r)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle) {
                    val texts = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val conf = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    heard.set(JSONObject().put("id", "heard").put("text", texts.firstOrNull() ?: "")
                        .put("confidence", conf?.firstOrNull() ?: JSONObject.NULL).put("alternatives", JSONArray(texts)))
                    done.countDown()
                }
                override fun onError(code: Int) {
                    refused = code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                    failed.set(speechError(code)); done.countDown()
                }
                override fun onReadyForSpeech(b: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            r.startListening(intent)
        }
        try {
            if (!done.await(25, TimeUnit.SECONDS)) throw Problem("Heard nothing in time")
        } finally { front.main.post { rec.get()?.destroy() } }
        if (refused) throw Refused()
        failed.get()?.let { throw Problem(it) }
        return heard.get()
    }

    private fun speechError(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH -> "Heard nothing it could make out"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Heard nothing"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "The speech recogniser needs the network"
        SpeechRecognizer.ERROR_AUDIO -> "The microphone couldn't be read"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Boldly may not use the microphone"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech recogniser is busy"
        else -> "The speech recogniser failed ($code)"
    }

    private var tts: TextToSpeech? = null
    private val ttsReady = CountDownLatch(1)
    @Volatile private var ttsOK = false

    private fun voice(): TextToSpeech {
        synchronized(this) {
            if (tts == null) front.main.post { synchronized(this) { tts = TextToSpeech(context) { s -> ttsOK = s == TextToSpeech.SUCCESS; ttsReady.countDown() } } }
        }
        if (!ttsReady.await(5, TimeUnit.SECONDS)) throw Problem("The phone's voice didn't start in time")
        if (!ttsOK) throw Problem("This phone has no text-to-speech voice")
        return synchronized(this) { tts!! }
    }

    private fun say(text: String, language: String): JSONObject {
        val t = voice()
        if (language.isNotEmpty()) {
            val r = t.setLanguage(Locale.forLanguageTag(language))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) throw Problem("The phone's voice has no $language")
        }
        val id = UUID.randomUUID().toString()
        val done = CountDownLatch(1)
        val failed = AtomicReference<String>()
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String) {}
            override fun onDone(u: String) { if (u == id) done.countDown() }
            @Deprecated("old") override fun onError(u: String) { if (u == id) { failed.set("The phone couldn't say it"); done.countDown() } }
            override fun onError(u: String, code: Int) { if (u == id) { failed.set("The phone couldn't say it ($code)"); done.countDown() } }
        })
        if (t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) throw Problem("The phone couldn't say it")
        if (!done.await(25, TimeUnit.SECONDS)) throw Problem("Still speaking when time ran out")
        failed.get()?.let { throw Problem(it) }
        return JSONObject()
    }

    // ---- Location ---------------------------------------------------------------

    private fun locationReady(): LocationManager {
        val lm = svc<LocationManager>() ?: throw Problem("This phone has no location")
        if (!lm.isLocationEnabled) throw Problem("Location is off")
        return lm
    }

    private fun gnssReady(): LocationManager {
        front.need("precise location", Manifest.permission.ACCESS_FINE_LOCATION)
        if (!front.granted(Manifest.permission.ACCESS_FINE_LOCATION)) throw Problem("Satellites need precise location. Allow it for Boldly in Android's settings.")
        return locationReady()
    }

    @android.annotation.SuppressLint("MissingPermission") // asked for first
    @Suppress("DEPRECATION") // requestSingleUpdate below Android 11
    private fun locate(precise: Boolean, seconds: Int): JSONObject {
        if (precise) front.need("location", Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        else front.need("location", Manifest.permission.ACCESS_COARSE_LOCATION)
        val fine = front.granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = locationReady()
        // No Google services on /e/OS: Android's own fused provider where there is one, else GPS or networks.
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER) && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            fine && precise && lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> throw Problem("No location source is on")
        }
        val got = AtomicReference<Location>()
        val done = CountDownLatch(1)
        if (Build.VERSION.SDK_INT >= 30) {
            val cancel = CancellationSignal()
            lm.getCurrentLocation(provider, cancel, front.main::post) { l -> got.set(l); done.countDown() }
            if (!done.await(seconds * 1000L, TimeUnit.MILLISECONDS)) cancel.cancel()
        } else {
            val l = android.location.LocationListener { loc -> got.set(loc); done.countDown() }
            lm.requestSingleUpdate(provider, l, front.main.looper)
            if (!done.await(seconds * 1000L, TimeUnit.MILLISECONDS)) lm.removeUpdates(l)
        }
        val loc = got.get() ?: lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
            ?: throw Problem("No fix in time. Try again outside, or with Wi-Fi on.")
        val lat = "%.6f".format(Locale.ROOT, loc.latitude)
        val lon = "%.6f".format(Locale.ROOT, loc.longitude)
        return JSONObject().put("id", "place").put("title", "Here").put("latitude", lat).put("longitude", lon)
            .put("accuracy", Math.round(loc.accuracy)).put("source", source(loc.provider))
            .put("time", Instant.ofEpochMilli(loc.time).toString())
            .put("map", "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=17/$lat/$lon").apply {
                if (loc.hasAltitude()) put("altitude", "${Math.round(loc.altitude)} m")
                if (loc.hasSpeed() && loc.speed > 0.5f) put("speed", "${Math.round(loc.speed * 3.6f)} km/h")
            }
    }

    private fun source(p: String?) = when (p) { null -> "phone"; LocationManager.GPS_PROVIDER -> "GPS"; LocationManager.NETWORK_PROVIDER -> "networks"; "fused" -> "GPS and networks"; else -> p }

    // ---- Sensors ----------------------------------------------------------------

    private fun sensorsReady() = svc<SensorManager>() ?: throw Problem("This phone has no sensors")

    private fun sensorList() = JSONArray(sensorsReady().getSensorList(Sensor.TYPE_ALL).map { s ->
        JSONObject().put("id", "${s.type}:${s.name}").put("name", s.name).put("vendor", s.vendor)
            .put("kind", s.stringType.substringAfterLast('.').replace('_', ' '))
    })

    private val readTypes = intArrayOf(Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE, Sensor.TYPE_AMBIENT_TEMPERATURE,
        Sensor.TYPE_RELATIVE_HUMIDITY, Sensor.TYPE_PROXIMITY, Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_ACCELEROMETER)

    private fun sensorsRead(seconds: Int): JSONArray {
        val sm = sensorsReady()
        if (sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null) runCatching { front.need("step counting", Manifest.permission.ACTIVITY_RECOGNITION) }
        val want: List<Sensor> = readTypes.toList().mapNotNull { t -> sm.getDefaultSensor(t) }
            .filter { it.type != Sensor.TYPE_STEP_COUNTER || front.granted(Manifest.permission.ACTIVITY_RECOGNITION) }
        if (want.isEmpty()) throw Problem("This phone has none of the sensors Boldly reads")
        val got = LinkedHashMap<Int, FloatArray>()
        val done = CountDownLatch(want.size)
        val t = HandlerThread("boldly-sensors").apply { start() }
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { synchronized(got) { if (got.put(e.sensor.type, e.values.clone()) == null) done.countDown() } }
            override fun onAccuracyChanged(s: Sensor, a: Int) {}
        }
        try {
            want.forEach { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_NORMAL, Handler(t.looper)) }
            done.await(seconds * 1000L, TimeUnit.MILLISECONDS)
        } finally { sm.unregisterListener(l); t.quitSafely() }
        return JSONArray(synchronized(got) { want.mapNotNull { s -> got[s.type]?.let { reading(s, it) } } })
    }

    private fun reading(s: Sensor, v: FloatArray): JSONObject {
        val (name, value, unit) = when (s.type) {
            Sensor.TYPE_LIGHT -> Triple("Light", Math.round(v[0]).toString(), "lux")
            Sensor.TYPE_PRESSURE -> Triple("Air pressure", "%.1f".format(Locale.ROOT, v[0]), "hPa")
            Sensor.TYPE_AMBIENT_TEMPERATURE -> Triple("Temperature", "%.1f".format(Locale.ROOT, v[0]), "°C")
            Sensor.TYPE_RELATIVE_HUMIDITY -> Triple("Humidity", Math.round(v[0]).toString(), "%")
            Sensor.TYPE_PROXIMITY -> Triple("Something near", if (v[0] < s.maximumRange) "yes" else "no", "")
            Sensor.TYPE_STEP_COUNTER -> Triple("Steps since the phone started", v[0].toLong().toString(), "")
            else -> Triple("Lying", lying(v), "")
        }
        return JSONObject().put("id", s.stringType).put("name", name).put("value", value).put("unit", unit)
    }

    private fun lying(g: FloatArray): String {
        val x = Math.abs(g[0]); val y = Math.abs(g[1]); val z = Math.abs(g[2])
        return when { z > x && z > y -> if (g[2] > 0) "face up" else "face down"; y > x -> if (g[1] > 0) "upright" else "upside down"; else -> "on its side" }
    }

    // ---- Sound ------------------------------------------------------------------

    private fun audio() = svc<AudioManager>() ?: throw Problem("This phone has no sound")

    private val names = listOf("ring", "media", "alarm", "notification", "call")

    private fun stream(name: String) = when (name) {
        "ring" -> AudioManager.STREAM_RING; "media" -> AudioManager.STREAM_MUSIC; "alarm" -> AudioManager.STREAM_ALARM
        "notification" -> AudioManager.STREAM_NOTIFICATION; "call" -> AudioManager.STREAM_VOICE_CALL
        else -> throw Problem("No sound called $name")
    }

    private fun sound(): JSONObject {
        val am = audio()
        val o = JSONObject().put("id", "sound").put("title", "Sound").put("mode", when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal" })
        val vols = JSONArray()
        names.forEach { n ->
            val s = stream(n); val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
            val pct = if (max > min) Math.round((am.getStreamVolume(s) - min) * 100f / (max - min)) else 0
            o.put(n, pct)
            vols.put(JSONObject().put("label", n.replaceFirstChar { it.uppercase() }).put("value", "$pct%"))
        }
        o.put("volumes", vols)
        when (svc<NotificationManager>()?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> o.put("dnd", "priority only")
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> o.put("dnd", "alarms only")
            NotificationManager.INTERRUPTION_FILTER_NONE -> o.put("dnd", "total silence")
        }
        return o
    }

    private fun soundMode(mode: String): JSONObject {
        val m = when (mode) { "normal" -> AudioManager.RINGER_MODE_NORMAL; "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; "silent" -> AudioManager.RINGER_MODE_SILENT; else -> throw Problem("No ringer mode $mode") }
        try { audio().ringerMode = m } catch (e: SecurityException) { throw Problem(dndWhy()) }
        return sound()
    }

    private fun soundVolume(name: String, level: Int): JSONObject {
        val am = audio(); val s = stream(name); val min = am.getStreamMinVolume(s); val max = am.getStreamMaxVolume(s)
        try { am.setStreamVolume(s, min + Math.round(level.coerceIn(0, 100) * (max - min) / 100f), AudioManager.FLAG_SHOW_UI) }
        catch (e: SecurityException) { throw Problem(dndWhy()) }
        return sound()
    }

    private fun dndWhy() = if (svc<NotificationManager>()?.isNotificationPolicyAccessGranted == false)
        "Do Not Disturb is in the way. Allow Do Not Disturb access for Boldly in Android's settings."
    else "Android refused while Do Not Disturb is on"

    // ---- Screen -----------------------------------------------------------------

    private fun screen(): JSONObject {
        val a = front.shown("The screen").window.attributes
        val b = a.screenBrightness
        return JSONObject().put("id", "screen").put("title", "Screen")
            .put("awake", (a.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
            .put("brightness", if (b < 0) JSONObject.NULL else Math.round(b * 100))
            .put("shown", if (b < 0) "Phone's own" else "${Math.round(b * 100)}%")
    }

    private fun screenAwake(on: Boolean) = front.onMain {
        val w = front.shown("Keeping the screen awake").window
        if (on) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen()
    }

    private fun screenBrightness(level: Int) = front.onMain {
        val w = front.shown("Brightness").window
        w.attributes = w.attributes.apply { screenBrightness = if (level < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else maxOf(0.01f, level.coerceAtMost(100) / 100f) }
        screen()
    }

    companion object {
        fun bytes(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(Locale.ROOT, b / (1L shl 30).toDouble()) else "${b shr 20} MB"
        fun uptime(ms: Long): String { val m = ms / 60_000; val h = m / 60; val d = h / 24
            return if (d > 0) "$d d ${h % 24} h" else if (h > 0) "$h h ${m % 60} min" else "$m min" }
        fun hex(b: ByteArray) = b.joinToString(":") { "%02X".format(it) }
        fun channel(mhz: Int) = when { mhz == 2484 -> 14; mhz in 2412..2483 -> (mhz - 2407) / 5; mhz in 5955..7115 -> (mhz - 5950) / 5; mhz in 5000..5899 -> (mhz - 5000) / 5; else -> 0 }
        fun security(caps: String?) = when {
            caps == null -> "Open"; caps.contains("SAE") -> "WPA3"
            caps.contains("WPA2") || caps.contains("RSN") -> if (caps.contains("EAP")) "WPA2 Enterprise" else "WPA2"
            caps.contains("WPA") -> "WPA"; caps.contains("WEP") -> "WEP"; else -> "Open"
        }
        @Suppress("DEPRECATION")
        fun width(w: Int) = when (w) {
            android.net.wifi.ScanResult.CHANNEL_WIDTH_40MHZ -> 40; android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            android.net.wifi.ScanResult.CHANNEL_WIDTH_160MHZ, android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            android.net.wifi.ScanResult.CHANNEL_WIDTH_320MHZ -> 320; else -> 20
        }
    }
}
