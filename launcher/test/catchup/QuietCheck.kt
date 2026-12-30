package casa.cassidy.boldly

import org.json.JSONObject
import java.util.Calendar

private var bad = 0
private fun check(what: String, ok: Boolean) { if (!ok) { bad++; println("FAIL $what") } else println("ok   $what") }

// Wednesday 30 December 2026 at h:m (+ days).
private fun at(h: Int, m: Int = 0, plus: Int = 0) = Calendar.getInstance().apply {
    set(2026, Calendar.DECEMBER, 30, h, m, 0); set(Calendar.MILLISECOND, 0); add(Calendar.DAY_OF_YEAR, plus)
}.timeInMillis

fun main() {
    val rules = Quiet.rules(JSONObject("""{"quiet": [
        {"what": "mail", "from": "18:00", "until": "09:00", "days": ["mon", "tue", "wed", "thu", "fri"]},
        {"what": "groups", "from": "22:00", "until": "07:00"},
        {"apps": ["com.strava"], "from": "00:00", "until": "24:00"},
        {"what": "all", "from": "nonsense", "until": "07:00"}
    ]}"""))
    check("bad rule skipped", rules.size == 3)
    val mail = Note("m", "com.google.android.gm", "Gmail", "email", "Boss", "Quarterly")
    val group = Note("g", "com.whatsapp", "WhatsApp", "msg", "Climbing", "Ana: hi", conversation = "Climbing", group = true)
    val mum = Note("p", "com.whatsapp", "WhatsApp", "msg", "Mum", "Call me")
    val call = Note("c", "com.android.dialer", "Phone", "call", "Missed call", "Mum")
    val strava = Note("s", "com.strava", "Strava", "social", "Kudos", "Ana gave you kudos")
    val code = Note("o", "com.whatsapp", "WhatsApp", "msg", "Bank", "Your code is 482913")

    check("work email at 20:00 waits until 09:00", Quiet.until(mail, at(20), rules) == at(9, 0, 1))
    check("work email at 08:00 waits until 09:00", Quiet.until(mail, at(8), rules) == at(9))
    check("email at noon comes", Quiet.until(mail, at(12), rules) == null)
    check("Saturday evening email isn't held by a weekday rule", Quiet.until(mail, at(20, 0, 3), rules) == null)
    check("Saturday morning still held from Friday's rule", Quiet.until(mail, at(8, 0, 3), rules) == at(9, 0, 3))
    check("groups at 23:00 wait until 07:00", Quiet.until(group, at(23), rules) == at(7, 0, 1))
    check("a person is not a group", Quiet.until(mum, at(23), rules) == null)
    check("a call is never held", Quiet.until(call, at(23), Quiet.rules(JSONObject("""{"quiet": [{"from": "22:00", "until": "07:00"}]}"""))) == null)
    check("a code is never held", Quiet.until(code, at(23), Quiet.rules(JSONObject("""{"quiet": [{"from": "22:00", "until": "07:00"}]}"""))) == null)
    check("an app held all day", Quiet.until(strava, at(15), rules) == at(0, 0, 1))
    check("starred is never held", Quiet.until(group, at(23), rules, starred = listOf("climbing")) == null)
    check("priority is never held", Quiet.until(Note("i", "com.whatsapp", "WhatsApp", "msg", "Climbing", "x", conversation = "Climbing", group = true, important = true), at(23), rules) == null)

    if (bad > 0) { println("$bad failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
