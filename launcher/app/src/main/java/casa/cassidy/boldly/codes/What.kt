package casa.cassidy.boldly.codes

// What a code says, in a line a list can show: a link's site, a Wi-Fi
// network's name, the last digits of a card number. Never a password.
class What(val kind: String, val line: String, val link: String? = null, val wifi: Wifi? = null) {
    class Wifi(val ssid: String, val password: String, val security: String, val hidden: Boolean)

    companion object {
        fun of(text: String): What {
            val t = text.trim()
            val low = t.lowercase()
            return when {
                low.startsWith("http://") || low.startsWith("https://") -> What("link", "Link · ${site(t)}", t)
                low.startsWith("wifi:") -> wifi(t).let { w -> What("wifi", "Wi-Fi · ${w.ssid.ifEmpty { "a network" }}", wifi = w) }
                low.startsWith("mailto:") -> What("email", "Email · ${t.substring(7).substringBefore('?')}")
                low.startsWith("tel:") -> What("phone", "Phone · ${t.substring(4)}")
                low.startsWith("geo:") -> What("place", "A place", t)
                low.startsWith("begin:vcard") -> What("contact", "Contact · ${Regex("(?im)^FN:(.*)$").find(t)?.groupValues?.get(1)?.trim() ?: "a person"}")
                low.startsWith("begin:vevent") || low.startsWith("begin:vcalendar") ->
                    What("event", "Event · ${Regex("(?im)^SUMMARY:(.*)$").find(t)?.groupValues?.get(1)?.trim() ?: "a plan"}")
                t.isNotEmpty() && t.all { it.isDigit() || it == ' ' || it == '-' } -> What("number", "Number ending ${t.filter(Char::isDigit).takeLast(4)}")
                else -> What("text", t.replace(Regex("\\s+"), " ").let { if (it.length > 40) it.take(39) + "…" else it })
            }
        }

        private fun site(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

        // WIFI:T:WPA;S:Home;P:secret;H:false;; with \ escaping ; , : and \.
        fun wifi(text: String): Wifi {
            val fields = HashMap<String, String>()
            val body = text.substring(5)
            var key = StringBuilder(); var value = StringBuilder(); var inValue = false; var i = 0
            while (i < body.length) {
                val c = body[i]
                when {
                    c == '\\' && i + 1 < body.length -> { (if (inValue) value else key).append(body[i + 1]); i++ }
                    !inValue && c == ':' -> inValue = true
                    c == ';' -> { if (key.isNotEmpty()) fields[key.toString().uppercase()] = value.toString(); key = StringBuilder(); value = StringBuilder(); inValue = false }
                    else -> (if (inValue) value else key).append(c)
                }
                i++
            }
            if (key.isNotEmpty()) fields[key.toString().uppercase()] = value.toString()
            return Wifi(fields["S"].orEmpty(), fields["P"].orEmpty(), fields["T"].orEmpty().ifEmpty { if (fields["P"].isNullOrEmpty()) "nopass" else "WPA" },
                fields["H"].equals("true", ignoreCase = true))
        }
    }
}

// Names said or typed: "World Coffee." and "world coffee " are the same card.
object Names {
    fun tidy(s: String) = s.trim().trimEnd('.', ',', '!', '?', ';', ':').trim().replace(Regex("\\s+"), " ")
}
