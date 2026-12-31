package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import org.json.JSONObject
import java.util.Calendar

// What can start a routine by itself (`when <event> as <name>`), and where
// each event comes from. Nothing runs all the time for this: every event is
// something Android already tells Boldly (charging, unlock, Wi-Fi, a
// Bluetooth device, a notification through catch-up's listener, an alarm).
// Each one hands its reading to Starts.fire, which runs the routines on it.
object Events {
    // One event as the phone offers it: what it gives, in the words the
    // picker shows. play: offered in the Play build too.
    class Event(val id: String, val title: String, val sub: String, val glyph: String, val group: String,
                val gives: List<String>, val play: Boolean = true, val said: (JSONObject) -> String)

    val ALL = listOf(
        Event("power.plugged", "Starts charging", "Gives how full it is", "battery", "THIS PHONE", listOf("level")) { "You plugged it in" },
        Event("power.unplugged", "Stops charging", "Gives how full it is", "battery", "THIS PHONE", listOf("level")) { "You unplugged it" },
        Event("battery.low", "Battery runs low", "When Android says it's low, about 15%", "battery", "THIS PHONE", listOf("level")) { "The battery is low" },
        Event("screen.unlocked", "You unlock it", "Gives first: the first unlock after 5:00 today", "lock", "THIS PHONE", listOf("first", "hour")) { r ->
            if (r.optBoolean("first")) "Your first unlock today" else "You unlocked it"
        },
        Event("wifi.joined", "Joins a Wi-Fi", "Gives its name", "wifi", "THIS PHONE", listOf("name")) { r ->
            r.optString("name").ifEmpty { null }?.let { "Joined $it" } ?: "Joined a Wi-Fi"
        },
        Event("wifi.left", "Leaves Wi-Fi", "Gives the name it was on", "wifi", "THIS PHONE", listOf("name")) { r ->
            r.optString("name").ifEmpty { null }?.let { "Left $it" } ?: "Left Wi-Fi"
        },
        Event("bluetooth.connected", "A Bluetooth device connects", "Car, speaker, watch. Gives its name", "bluetooth", "NEARBY AND MESSAGES", listOf("name", "address")) { r ->
            "${r.optString("name").ifEmpty { "A device" }} connected"
        },
        Event("bluetooth.disconnected", "A Bluetooth device goes", "Gives its name", "bluetooth", "NEARBY AND MESSAGES", listOf("name", "address")) { r ->
            "${r.optString("name").ifEmpty { "A device" }} went"
        },
        Event("notification.new", "A notification comes in", "Gives who, which app, and the words", "bell", "NEARBY AND MESSAGES", listOf("app", "from", "text", "group")) { r ->
            "${r.optString("from").ifEmpty { r.optString("app").ifEmpty { "Something" } }} sent a notification"
        },
        Event("place.arrived", "You arrive at a place", "Home, work, a place you pick", "place", "TIME AND PLACE", listOf("place"), play = false) { r ->
            "You got to ${r.optString("place").ifEmpty { "a place" }}"
        },
        Event("place.left", "You leave a place", "Gives which place", "place", "TIME AND PLACE", listOf("place"), play = false) { r ->
            "You left ${r.optString("place").ifEmpty { "a place" }}"
        },
    )

    fun of(id: String) = ALL.firstOrNull { it.id == id }

    // The events this build offers: the Play build leaves places out, since
    // they need location all the time.
    fun offered(c: Context) = ALL.filter { it.play || !c.resources.getBoolean(R.bool.play) }

    // ---- Listening --------------------------------------------------------

    @Volatile private var started = false
    private var wifiName: String? = null
    private var onWifi = false

    // Starts listening, once per process (Boldly's process lives with home).
    // Bluetooth and alarms come through StartsReceiver even when it doesn't.
    fun start(context: Context) {
        if (started) return
        started = true
        val c = context.applicationContext
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW); addAction(Intent.ACTION_USER_PRESENT)
        }
        c.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_POWER_CONNECTED -> raise(c, "power.plugged", JSONObject().put("level", level(c)))
                    Intent.ACTION_POWER_DISCONNECTED -> raise(c, "power.unplugged", JSONObject().put("level", level(c)))
                    Intent.ACTION_BATTERY_LOW -> raise(c, "battery.low", JSONObject().put("level", level(c)))
                    Intent.ACTION_USER_PRESENT -> raise(c, "screen.unlocked", unlocked(c))
                }
            }
        }, f, Context.RECEIVER_NOT_EXPORTED)
        watchWifi(c)
    }

    private fun level(c: Context) = c.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1

    // first: the first unlock after 5:00 today (the morning one).
    private fun unlocked(c: Context): JSONObject {
        val now = Calendar.getInstance()
        val day = "${now.get(Calendar.YEAR)}-${now.get(Calendar.DAY_OF_YEAR)}"
        val p = c.getSharedPreferences("boldly-starts", Context.MODE_PRIVATE)
        val first = now.get(Calendar.HOUR_OF_DAY) >= 5 && p.getString("unlock-day", "") != day
        if (first) p.edit().putString("unlock-day", day).apply()
        return JSONObject().put("first", first).put("hour", now.get(Calendar.HOUR_OF_DAY))
    }

    // Wi-Fi comes and goes. Android only gives the network's name to an app
    // with location (in the background: all the time), so without it the
    // name is "" and places by Wi-Fi can't match.
    private fun watchWifi(c: Context) {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        fun joined(caps: NetworkCapabilities) {
            val name = ((caps.transportInfo as? WifiInfo)?.ssid ?: "").trim('"').takeUnless { it == WifiManagerUnknown } ?: ""
            if (onWifi && name == wifiName) return
            onWifi = true; wifiName = name
            raise(c, "wifi.joined", JSONObject().put("name", name))
            Places.wifi(c, name, joined = true)
        }
        fun lost() {
            if (!onWifi) return
            val name = wifiName.orEmpty()
            onWifi = false; wifiName = null
            raise(c, "wifi.left", JSONObject().put("name", name))
            Places.wifi(c, name, joined = false)
        }
        // Android 12+ hides the Wi-Fi name unless the callback asks for location info.
        val cb = if (android.os.Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = joined(caps)
            override fun onLost(n: Network) = lost()
        } else object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = joined(caps)
            override fun onLost(n: Network) = lost()
        }
        cm.registerNetworkCallback(req, cb)
    }
    private const val WifiManagerUnknown = "<unknown ssid>"

    // The Wi-Fi it's on now, by name; "" when not on one or Android hides it.
    fun wifiNow(): String = if (onWifi) wifiName.orEmpty() else ""

    // An event happened: its routines run, off the main thread.
    fun raise(context: Context, event: String, reading: JSONObject) {
        val c = context.applicationContext
        Thread { runCatching { Starts.fire(c, event, reading) } }.start()
    }
}

// Events that come even when Boldly's process isn't running: Bluetooth
// devices (Android still delivers these), the clock (time.at), places, and
// a restart, which books the alarms again.
class StartsReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        Thread {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> { BootLog.mark("starts sync start"); Starts.sync(context); BootLog.mark("starts sync done") }
                    BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        val d = (if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE))
                        val name = runCatching { d?.alias ?: d?.name }.getOrNull().orEmpty()
                        val ev = if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) "bluetooth.connected" else "bluetooth.disconnected"
                        Starts.fire(context, ev, JSONObject().put("name", name).put("address", runCatching { d?.address }.getOrNull().orEmpty()))
                    }
                    Starts.AT -> intent.getStringExtra("routine")?.let { Starts.atDue(context, it) }
                    Places.NEAR -> Places.near(context, intent)
                }
            } catch (_: Exception) {} finally { done.finish() }
        }.start()
    }
}
