package casa.cassidy.boldly

import android.content.Context
import android.graphics.Color
import android.util.TypedValue

fun Context.dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
fun Context.sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

// Boldly's colours. theme.json can change paper, ink and accent.
// card is chips, menus and sheets; muted is quieter text. dark picks dark
// status bar handling and the dark icon style.
class Look(val paper: Int, val ink: Int, val accent: Int, val card: Int = Color.WHITE, muted: Int? = null, val dark: Boolean = false) {
    val soft = muted ?: Color.argb(150, Color.red(ink), Color.green(ink), Color.blue(ink))
    // Cards on home: the card colour, slightly see-through.
    val glass get() = Color.argb(if (dark) 235 else 230, Color.red(card), Color.green(card), Color.blue(card))

    companion object {
        val DEFAULT = Look(Color.parseColor("#F7F5F0"), Color.parseColor("#1A2444"), Color.parseColor("#1F6CC4"))
        val NIGHT = Look(Color.parseColor("#121A33"), Color.parseColor("#EEF1FA"), Color.parseColor("#7DB3FF"), Color.parseColor("#1F2849"), Color.parseColor("#B4BDD8"), true)
    }
}
