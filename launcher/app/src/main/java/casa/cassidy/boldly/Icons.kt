package casa.cassidy.boldly

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.sqrt

// Draws every app icon in Boldly's style: the app's logo in its own colour,
// deepened so it reads on a light background, inside a circle tinted with
// that colour and edged once in it. The logo is the app's monochrome
// (themed icon) layer, else the silhouette of its foreground layer, else the
// logo lifted off the icon's background colours, else a monogram.
// IconStore caches the results.
class Icons(private val pm: PackageManager) {
    // Everything is in the bitmap; the launcher adds no border or shadow,
    // so there is only ever one edge.
    // filled (the default): a solid disc in the app's colour with its logo
    // in white. Otherwise a pale disc, a ring and the logo in the colour.
    fun circle(pkg: String, size: Int, icon: Drawable = pm.getApplicationIcon(pkg), label: CharSequence = pkg, dark: Boolean = false, filled: Boolean = true): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Dark: the colour lifted to read on night blue (Firefox stays
        // orange); logos with no colour of their own go soft white.
        val ring = if (filled) 0f else if (dark) size / 38f else size / 30f
        val r = size / 2f - ring / 2
        val colour: Int
        if (filled) {
            // The brand's own deep colour in both looks, so white reads on it.
            val disc = brand(flat(icon, size), light = true) ?: if (dark) FILLED_NIGHT_NEUTRAL else NEUTRAL
            canvas.drawCircle(size / 2f, size / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = disc })
            colour = Color.WHITE
        } else {
            colour = brand(flat(icon, size), light = !dark, dark = dark) ?: if (dark) NIGHT_NEUTRAL else NEUTRAL
            canvas.drawCircle(size / 2f, size / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) mix(NIGHT_FILL, colour, 0.20f) else mix(Color.WHITE, colour, 0.11f) })
            canvas.drawCircle(size / 2f, size / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ring
                color = colour
            })
        }
        val glyph = glyph(pkg, icon, size)
        if (glyph == null) return bitmap.also { monogram(canvas, label, size, colour, Typeface.DEFAULT_BOLD) }
        // Sized by the logo's own visible shape, not its artwork's padding, so
        // every brand reads at a glance: equal weight (the same area for a
        // square N as for a wordmark), never wider or taller than fits inside
        // the ring.
        // Small or faint outlying bits (a flash dot, fading waves) barely
        // count: the box holds the logo's weight, not its last pixel. Every
        // part of it still stays inside the ring.
        val box = weighed(glyph) ?: return bitmap.also { monogram(canvas, label, size, colour, Typeface.DEFAULT_BOLD) }
        val k = minOf(WEIGHT * size / sqrt(box.w * box.h), REACH * size / maxOf(box.w, box.h), INSIDE * size / box.reach)
        canvas.save()
        // Faint backing or long shadows lifted with the logo never spill past the ring.
        canvas.clipPath(android.graphics.Path().apply { addCircle(size / 2f, size / 2f, r - ring / 2, android.graphics.Path.Direction.CW) })
        canvas.translate(size / 2f, size / 2f)
        canvas.scale(k, k)
        canvas.drawBitmap(glyph, -box.cx, -box.cy, tint(colour))
        canvas.restore()
        return bitmap
    }

    // The app's colour: the commonest clearly coloured pixel of its icon,
    // brightened and softened until it reads on the night tile (deepened for
    // Boldly's light circles). Null for an app with no colour of its own
    // (black, white, grey icons).
    fun brand(b: Bitmap, light: Boolean = false, dark: Boolean = false): Int? {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val hsv = FloatArray(3)
        val count = IntArray(4096)
        // A logo drawn in a gradient (Firefox, Instagram) spreads over many
        // exact colours, so none is common enough; the commonest hue still
        // is. Each hue keeps a running sum of its pixels for the fallback.
        // Soft, pastel logos only count when nothing stronger is there.
        val hues = IntArray(24)
        val sums = Array(24) { LongArray(3) }
        val soft = IntArray(24)
        val softSums = Array(24) { LongArray(3) }
        var opaque = 0
        for (p in px) {
            if (Color.alpha(p) < 200) continue
            opaque++
            Color.colorToHSV(p, hsv)
            if (hsv[1] <= 0.12f || hsv[2] <= 0.2f) continue
            val h = (hsv[0] / 15).toInt() % 24
            val strong = hsv[1] > 0.3f && hsv[2] > 0.25f
            if (strong) count[bucket(p)]++
            val (n, sum) = if (strong) hues to sums[h] else soft to softSums[h]
            n[h]++
            sum[0] += Color.red(p).toLong(); sum[1] += Color.green(p).toLong(); sum[2] += Color.blue(p).toLong()
        }
        if (opaque == 0) return null
        val best = count.indices.maxBy { count[it] }
        val hue = hues.indices.maxBy { hues[it] }
        val pale = soft.indices.maxBy { soft[it] }
        fun mean(sum: LongArray, n: Int) = Color.rgb((sum[0] / n).toInt(), (sum[1] / n).toInt(), (sum[2] / n).toInt())
        val pick = when {
            count[best] >= opaque * 0.04f -> centre(best)
            hues[hue] >= opaque * 0.04f -> mean(sums[hue], hues[hue])
            soft[pale] >= opaque * 0.08f -> mean(softSums[pale], soft[pale])
            else -> return null
        }
        if (dark) {
            val hsl = FloatArray(3)
            rgbToHsl(pick, hsl)
            hsl[1] = hsl[1].coerceAtMost(0.9f)
            hsl[2] = hsl[2].coerceAtLeast(0.66f)
            return hslToRgb(hsl)
        }
        Color.colorToHSV(pick, hsv)
        // On a light background the colour is deepened instead, so a pale
        // yellow logo still shows against white.
        hsv[1] = if (light) hsv[1].coerceIn(0.55f, 0.95f) else hsv[1].coerceIn(0.45f, 0.72f)
        hsv[2] = if (light) hsv[2].coerceIn(0.45f, 0.78f) else hsv[2].coerceAtLeast(0.88f)
        return Color.HSVToColor(hsv)
    }

    private fun rgbToHsl(c: Int, out: FloatArray) {
        val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val l = (max + min) / 2
        val d = max - min
        val s = if (d == 0f) 0f else d / (1 - kotlin.math.abs(2 * l - 1))
        val h = when {
            d == 0f -> 0f
            max == r -> 60 * (((g - b) / d) % 6)
            max == g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        out[0] = (h + 360) % 360; out[1] = s; out[2] = l
    }

    private fun hslToRgb(hsl: FloatArray): Int {
        val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
        val c = (1 - kotlin.math.abs(2 * l - 1)) * s
        val x = c * (1 - kotlin.math.abs((h / 60) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when ((h / 60).toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return Color.rgb(((r + m) * 255).toInt().coerceIn(0, 255), ((g + m) * 255).toInt().coerceIn(0, 255), ((b + m) * 255).toInt().coerceIn(0, 255))
    }

    private fun glyph(pkg: String, icon: Drawable, size: Int): Bitmap? {
        val mono = if (Build.VERSION.SDK_INT >= 33 && icon is AdaptiveIconDrawable) icon.monochrome else null
        if (mono != null) layer(mono, size).let { if (glyphlike(it, "monochrome", pkg)) return it }
        val fore = (icon as? AdaptiveIconDrawable)?.foreground?.let { layer(it, size) }
        if (fore != null && cover(fore) < 0.35f && glyphlike(fore, "foreground", pkg)) return fore
        val full = flat(icon, size)
        if (cover(full) < 0.35f) return full.takeIf { glyphlike(it, "silhouette", pkg) }
        return lift(full, pkg, NEAR, FAR) ?: lift(full, pkg, NEAR / 2, FAR / 2)
    }

    // Tries the lift at the given contrast; a faint logo needs the second,
    // more sensitive pass.
    private fun lift(full: Bitmap, pkg: String, near: Float, far: Float): Bitmap? {
        val lifted = lift(full, near, far)
        return lifted?.takeIf { glyphlike(it, "lift@$far", pkg) }
    }

    // Share of the tile that is opaque. An icon drawn on a transparent
    // background is already a silhouette.
    private fun cover(b: Bitmap): Float {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return px.count { Color.alpha(it) > 128 }.toFloat() / px.size
    }

    // Adaptive layers are 108dp with the visible 72dp in the middle.
    private fun layer(d: Drawable, size: Int): Bitmap {
        val span = size * GLYPH * 1.5f
        val off = (size - span) / 2
        return draw(d, size, off.toInt(), (off + span).toInt())
    }

    private fun flat(d: Drawable, size: Int): Bitmap {
        val off = size * (1 - GLYPH) / 2
        return draw(d, size, off.toInt(), (size - off).toInt())
    }

    private fun draw(d: Drawable, size: Int, from: Int, to: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(from, from, to, to)
        d.draw(Canvas(bitmap))
        return bitmap
    }

    // Lifts the logo off a full colour icon. The background is the commonest
    // colour along the icon's left and right edges, plus edge colours that
    // shade into it, so a gradient counts as background but a calendar's
    // header band does not; the commonest other colour is
    // the logo at full strength, and remaining detail is kept at a lower tone
    // so a white clock face still shows its hands. Photos and illustrations,
    // which have no dominant logo colour, give null.
    private fun lift(b: Bitmap, near: Float, far: Float): Bitmap? {
        val w = b.width
        val px = IntArray(w * w)
        b.getPixels(px, 0, w, 0, 0, w, w)

        val edge = IntArray(4096)
        for (y in 0 until w) {
            val row = y * w
            var first = -1
            var last = -1
            for (x in 0 until w) if (Color.alpha(px[row + x]) > 250) { if (first < 0) first = x; last = x }
            if (first < 0) continue
            edge[bucket(px[row + minOf(first + 2, last)])]++
            edge[bucket(px[row + maxOf(last - 2, first)])]++
        }
        val samples = edge.sum()
        if (samples == 0) return null
        val edges = edge.indices.filter { edge[it] > 0 }.sortedByDescending { edge[it] }.map(::centre)
        val bg = mutableListOf(edges[0])
        repeat(3) {
            for (c in edges) if (bg.size < BACKGROUNDS && c !in bg && bg.any { dist(c, it) < GRADIENT }) bg += c
        }
        fun away(p: Int) = bg.minOf { dist(p, it) }

        val logo = IntArray(4096)
        var count = 0
        for (p in px) if (Color.alpha(p) > 250 && away(p) > far) { logo[bucket(p)]++; count++ }
        if (count == 0) return null
        val ranked = logo.sortedDescending()
        var sum = 0
        val colours = ranked.indexOfFirst { sum += it; sum >= count * 0.8f } + 1
        if (colours > PHOTO) return null
        val primary = centre(logo.indices.maxBy { logo[it] })

        for (i in px.indices) {
            val p = px[i]
            val lift = ((away(p) - near) / (far - near)).coerceIn(0f, 1f)
            val tone = 1f - 0.55f * ((dist(p, primary) - near) / (far - near)).coerceIn(0f, 1f)
            px[i] = Color.argb((Color.alpha(p) * lift * tone).toInt(), 255, 255, 255)
        }
        return Bitmap.createBitmap(px, w, w, Bitmap.Config.ARGB_8888)
    }

    // A glyph covers a sensible share of the tile and is not a bare blob.
    // A plain disc has the lowest outline to area ratio there is, so when
    // the largest shape is most of the glyph and scores low, the glyph is a
    // blob with at most a speck beside it, and carries no detail worth showing.
    private fun glyphlike(b: Bitmap, step: String, pkg: String): Boolean {
        val w = b.width
        val px = IntArray(w * w)
        b.getPixels(px, 0, w, 0, 0, w, w)
        fun solid(i: Int) = Color.alpha(px[i]) > 153
        val seen = BooleanArray(px.size)
        val stack = IntArray(px.size)
        var total = 0
        var area = 0
        var outline = 0
        for (start in px.indices) {
            if (seen[start] || !solid(start)) continue
            var a = 0
            var o = 0
            var top = 0
            stack[top++] = start
            seen[start] = true
            while (top > 0) {
                val i = stack[--top]
                val x = i % w
                val y = i / w
                a++
                var edge = false
                for (n in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, i - w, i + w)) {
                    if (n < 0 || n >= px.size || !solid(n)) { edge = true; continue }
                    if (!seen[n]) { seen[n] = true; stack[top++] = n }
                }
                if (edge) o++
            }
            total += a
            if (a > area) { area = a; outline = o }
        }
        val cover = total.toFloat() / px.size
        val ratio = if (area == 0) 0f else outline.toFloat() * outline / area
        val blob = area > total * 0.8f && ratio < BLOB
        val ok = cover > 0.02f && cover < MOST && !blob
        return ok
    }

    // Where a logo's weight sits: the middle and size of the box holding all
    // but TRIM of its ink on each side, and how far its farthest drawn pixel
    // is from that middle. Null when nothing shows.
    class Weighed(val cx: Float, val cy: Float, val w: Float, val h: Float, val reach: Float)

    private fun weighed(b: Bitmap): Weighed? {
        val w = b.width; val hgt = b.height
        val px = IntArray(w * hgt)
        b.getPixels(px, 0, w, 0, 0, w, hgt)
        val cols = LongArray(w); val rows = LongArray(hgt)
        var total = 0L
        for (i in px.indices) {
            val a = Color.alpha(px[i]).toLong()
            if (a < 40) continue
            cols[i % w] += a; rows[i / w] += a; total += a
        }
        if (total == 0L) return null
        fun span(m: LongArray): Pair<Float, Float> {
            val cut = total * TRIM
            var acc = 0L; var lo = 0
            while (lo < m.size - 1 && acc + m[lo] < cut) { acc += m[lo]; lo++ }
            acc = 0L; var hi = m.size - 1
            while (hi > lo && acc + m[hi] < cut) { acc += m[hi]; hi-- }
            return lo.toFloat() to (hi + 1).toFloat()
        }
        val (l, r) = span(cols); val (t, bt) = span(rows)
        val cx = (l + r) / 2; val cy = (t + bt) / 2
        // Only clearly drawn parts set how far the logo reaches; faint ones are clipped at the ring.
        var far = 0f
        for (i in px.indices) {
            if (Color.alpha(px[i]) < SOLID) continue
            val dx = kotlin.math.abs(i % w + 0.5f - cx); val dy = kotlin.math.abs(i / w + 0.5f - cy)
            val d = sqrt(dx * dx + dy * dy)
            if (d > far) far = d
        }
        return Weighed(cx, cy, maxOf(r - l, 1f), maxOf(bt - t, 1f), maxOf(far, 1f))
    }

    private fun bucket(c: Int) = (Color.red(c) shr 4 shl 8) or (Color.green(c) shr 4 shl 4) or (Color.blue(c) shr 4)

    private fun centre(b: Int) = Color.rgb((b shr 8 and 15) * 16 + 8, (b shr 4 and 15) * 16 + 8, (b and 15) * 16 + 8)

    private fun dist(a: Int, b: Int): Float {
        val r = Color.red(a) - Color.red(b)
        val g = Color.green(a) - Color.green(b)
        val bl = Color.blue(a) - Color.blue(b)
        return sqrt((r * r + g * g + bl * bl).toFloat())
    }

    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )

    private fun monogram(canvas: Canvas, label: CharSequence, size: Int, ink: Int, face: Typeface) {
        val letter = label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = size * 0.42f
            typeface = face
            textAlign = Paint.Align.CENTER
        }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(letter, size / 2f, y, paint)
    }

    private fun tint(ink: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN)
    }

    companion object {
        // Bump when the drawing changes, so cached icons are redrawn.
        const val STYLE = 10
        // Most edge colours treated as background, for gradients.
        const val BACKGROUNDS = 12
        // Largest share of the tile a glyph may cover. A logo disc inside the
        // icon (Contacts, 0.52) fits; a whole full-bleed icon (about 0.6+) does not.
        const val MOST = 0.56f
        // Edge colours closer than this to the background shade into it.
        const val GRADIENT = 48f
        // Share of the tile the visible icon area takes up.
        const val GLYPH = 0.86f
        // Colour distances: below NEAR is the same colour, above FAR distinct.
        const val NEAR = 40f
        const val FAR = 90f
        // More colours than this to cover 80% of the logo means a picture.
        const val PHOTO = 40
        // Outline squared over area; a filled disc scores about 10.
        const val BLOB = 12f
        // Boldly circles: the colour for apps with none of their own, and
        // how big the glyph sits inside the ring.
        val NEUTRAL = Color.parseColor("#3a4052")
        val NIGHT_NEUTRAL = Color.parseColor("#D5DBEA")
        val NIGHT_FILL = Color.parseColor("#1C2547")
        // A filled icon for an app with no colour of its own, at night.
        val FILLED_NIGHT_NEUTRAL = Color.parseColor("#4A5372")
        // A logo's area as a share of the circle (its square root), and the
        // most its longest side may take.
        const val WEIGHT = 0.50f
        const val REACH = 0.64f
        // Share of a logo's ink left out on each side when finding its box,
        // and how far from the middle any part may reach (the ring is at 0.48).
        const val TRIM = 0.03f
        const val INSIDE = 0.43f
        const val SOLID = 128
    }
}
