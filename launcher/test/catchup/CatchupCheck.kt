package casa.cassidy.boldly

import org.json.JSONObject

private var failed = 0
private fun check(what: String, ok: Boolean) { if (!ok) { failed++; println("FAIL $what") } else println("ok   $what") }

fun main() {
    val now = 1_800_000_000_000L
    val min = 60_000L
    val notes = listOf(
        Note("w1", "com.whatsapp", "WhatsApp", "msg", "Maria Petrova", "Are we still on for lunch? I can do 1 or 1:30",
            messages = listOf(Message("Maria Petrova", "Morning!", now - 20 * min), Message("Maria Petrova", "Are we still on for lunch? I can do 1 or 1:30", now - 11 * min)),
            canReply = true, postedAt = now - 11 * min),
        Note("s1", "org.thoughtcrime.securesms", "Signal", "msg", "Teo", "Ще закъснея малко", canReply = true, choices = listOf("Ok", "No"), postedAt = now - 44 * min),
        Note("d1", "com.google.android.dialer", "Phone", "call", "2 missed calls", "Mum", postedAt = now - 37 * min),
        Note("g1", "com.whatsapp", "WhatsApp", "msg", "Climbing", "Ivo: anyone for Saturday?", conversation = "Climbing", group = true,
            messages = listOf(Message("Ivo", "anyone for Saturday?", now - 60 * min)), postedAt = now - 60 * min),
        Note("g2", "com.whatsapp", "WhatsApp", "msg", "Book club", "Sam, your pick?", conversation = "Book club", group = true,
            messages = listOf(Message("Ana", "Sam, your pick?", now - 30 * min)), postedAt = now - 30 * min),
        Note("m1", "com.google.android.gm", "Gmail", "email", "Vivacom", "Your invoice is due", big = "Your invoice is due by Friday", postedAt = now - 90 * min),
        Note("m2", "com.google.android.gm", "Gmail", "email", "Shop", "Your order has shipped", postedAt = now - 95 * min),
        Note("m3", "com.google.android.gm", "Gmail", "email", "News", "Weekly digest: 20% off", postedAt = now - 99 * min),
        Note("c1", "com.revolut.revolut", "Revolut", "", "Revolut", "Your verification code is 123456", postedAt = now - 3 * min),
        Note("c2", "com.bank", "Bank", "", "Bank", "Code 998877 for sign in", postedAt = now - 300 * min),
        Note("a1", "com.strava", "Strava", "social", "Strava", "Ivo gave you kudos", postedAt = now - 120 * min),
        Note("x1", "com.spotify.music", "Spotify", "transport", "Song", "Artist", postedAt = now - 5 * min),
    )
    val d = Catchup.digest(notes, me = "Sam", now = now)
    val people = d.getJSONArray("people")
    val names = (0 until people.length()).map { people.getJSONObject(it).optString("who") }
    check("people newest first, calls and mentions included: $names", names == listOf("Maria Petrova", "Book club", "Mum", "Teo"))
    val maria = people.getJSONObject(0)
    check("Maria counts 2 messages", maria.optInt("count") == 2)
    check("Maria can be replied to by key", maria.optString("reply") == "w1")
    check("yes/no question gets Yes first", maria.getJSONArray("suggest").optString(0) == "Yes")
    val teo = people.getJSONObject(3)
    check("app's own choices win", teo.getJSONArray("suggest").toString() == "[\"Ok\",\"No\"]")
    val mum = people.getJSONObject(2)
    check("missed calls counted from the dialer", mum.optString("kind") == "call" && mum.getJSONObject("calls").optInt("count") == 2)
    val wait = d.getJSONObject("wait")
    check("group that doesn't name you can wait", wait.getJSONArray("groups").length() == 1 && wait.getJSONArray("groups").getJSONObject(0).optString("who") == "Climbing")
    check("app noise can wait", wait.getJSONArray("apps").length() == 1)
    val mail = wait.getJSONObject("mail")
    check("email: one needs you, one receipt, one skipped", mail.getJSONArray("need").length() == 1 && mail.optInt("receipts") == 1 && mail.optInt("skipped") == 1)
    check("fresh code shown, old one skipped", wait.getJSONObject("codes").getJSONArray("fresh").length() == 1 && wait.getJSONObject("codes").optInt("old") == 1)
    check("sentence: ${d.optString("says")}", d.optString("says") == "Maria, Book and Teo wrote. Mum called twice. One email needs you.")

    // A person who also called folds into one item.
    val both = Catchup.digest(listOf(
        Note("w", "com.whatsapp", "WhatsApp", "msg", "Mum", "Call me", canReply = true, postedAt = now - 2 * min),
        Note("d", "com.android.dialer", "Phone", "call", "Missed call", "Mum", postedAt = now - 5 * min)), now = now)
    val one = both.getJSONArray("people")
    check("calls fold into that person", one.length() == 1 && one.getJSONObject(0).has("calls"))
    check("sentence for one person: ${both.optString("says")}", both.optString("says") == "Mum wrote. Mum called.")

    check("quiet morning", Catchup.digest(emptyList(), now = now).optString("says") == "All caught up.")
    check("only noise", Catchup.digest(listOf(notes[10]), now = now).optString("says") == "Nothing needs you.")

    val share = Catchup.shareText(d, setOf("Maria Petrova", "Mum"))
    check("share holds only who was picked", share.contains("Maria Petrova (WhatsApp): Morning! / Are we") && share.contains("Mum: 2 missed calls") && !share.contains("Teo"))

    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
