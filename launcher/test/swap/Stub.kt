package casa.cassidy.boldly
class App(val label: String)
class AppStore { fun resolve(s: String): App? = null }
fun org.json.JSONArray.list(): List<Any> = (0 until length()).map { get(it) }
