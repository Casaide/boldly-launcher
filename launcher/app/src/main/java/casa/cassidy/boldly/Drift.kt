package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.roundToInt

// The home background, with strands that slide. The picture stays the same
// picture: one GPU pass slips each line along itself in slow waves that
// travel up and to the right, so the strands seem to flow. It loops every
// minute without a seam. A touch sends an extra slip out from the finger
// that fades back into the flow.
//
// It runs only while home is on screen with nothing over it; behind All
// apps, a menu, a drag, another app or with the screen off it stops and
// draws nothing. The calm flow asks for about 30 frames a second, a touch
// for the full rate. Off in battery saver, when Android's animations are
// off, and below Android 13 (no runtime shaders there).
@SuppressLint("ViewConstructor")
class StrandsView(context: Context, private val still: () -> Boolean) : ImageView(context) {
    var look = Look.DEFAULT

    class Feel(
        val always: Boolean,  // keeps flowing while home is on screen
        val flow: Float,      // dp the lines slide in the calm flow
        val pace: Float,      // seconds for one wave of the flow to pass
        val slide: Float,     // dp of extra slip from a touch
        val speed: Float,     // dp a second that slip travels along the strands
        val width: Float,     // dp long, the stretch of line that slips at once
        val reach: Float,     // dp to each side of the finger that slips
        val settle: Float,    // seconds until a touch's slip has faded
    )

    var mode = "gentle"
        private set
    var feel = GENTLE
        private set

    // "off" | "gentle" | "lively" | true | false, or an object with "mode"
    // and any of the Feel names.
    fun configure(v: Any?) {
        val o = v as? org.json.JSONObject
        mode = when (o?.opt("mode") ?: v) { false, "off" -> "off"; "lively" -> "lively"; else -> "gentle" }
        val base = if (mode == "lively") LIVELY else GENTLE
        fun n(k: String, d: Float) = o?.optDouble(k, d.toDouble())?.toFloat() ?: d
        feel = Feel(o?.optBoolean("always", base.always) ?: base.always, n("flow", base.flow), n("pace", base.pace).coerceIn(2f, 60f),
            n("slide", base.slide), n("speed", base.speed), n("width", base.width).coerceAtLeast(10f),
            n("reach", base.reach).coerceAtLeast(10f), n("settle", base.settle).coerceIn(0.5f, 30f))
        if (mode == "off") { level = 0f; running = false }
        invalidate()
        resume()
    }

    private val shader = if (Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(AGSL) }.getOrNull() else null
    private val paint = Paint()
    private val matrix0 = Matrix()
    private var picture: Bitmap? = null
    private var running = false
    private var last = 0L
    private var t = 0f
    private var level = 0f
    private var sweep = false
    private var ripX = 0f
    private var ripY = 0f
    private var ripAge = 99f
    private val power = context.getSystemService(PowerManager::class.java)

    // False for a person's own picture: it stays still, no flow, no touch slip.
    var flows = true
        set(v) { if (field != v) { field = v; if (v) resume() else { running = false; level = 0f; invalidate() } } }

    private fun allowed() = flows && shader != null && mode != "off" && !power.isPowerSaveMode && android.animation.ValueAnimator.areAnimatorsEnabled()

    // Home is (maybe) on screen again: pick the flow back up.
    fun resume() {
        removeCallbacks(check)
        if (!allowed() || picture == null) return
        if (feel.always) start()
    }

    // Home went away (another app, screen off): stop everything.
    fun pause() {
        removeCallbacks(check)
        running = false
        level = 0f
        invalidate()
    }

    // While something covers home, look again now and then (no drawing).
    private val check = Runnable { if (!still()) start() else rewait() }
    private fun rewait() { removeCallbacks(check); postDelayed(check, 400) }

    private fun start() {
        if (running) return
        running = true; last = 0L; invalidate()
    }

    // A touch on home, or an unlock: an extra slip from here.
    fun wake(x: Float, y: Float, unlock: Boolean = false) {
        if (!allowed() || picture == null) return
        sweep = unlock
        ripX = x; ripY = y; ripAge = 0f
        start()
    }

    override fun setImageDrawable(d: android.graphics.drawable.Drawable?) {
        super.setImageDrawable(d)
        // While a new picture fades in, it's the one that's measured.
        val last = (d as? android.graphics.drawable.LayerDrawable)?.let { it.getDrawable(it.numberOfLayers - 1) } ?: d
        val bmp = (last as? BitmapDrawable)?.bitmap
        if (bmp !== picture) { picture = bmp; fit() }
    }

    // Where home sits in a wide picture, 0 (left edge) to 1 (right edge),
    // and whether the picture slides with the pages beside home.
    var focus = 0.5f
        set(v) { if (field != v) { field = v; fit() } }
    var spread = true
        set(v) { if (field != v) { field = v; fit() } }
    private var at = 0f
    private var leftPages = 0
    private var rightPages = 0
    private var base = 0f
    private var step = 0f
    private var top = 0f
    private var scale = 1f
    private var input: BitmapShader? = null

    // The pages moved: at is 0 on home, -1 on the first page to the left.
    fun pan(at: Float, left: Int, right: Int) {
        if (left != leftPages || right != rightPages) { leftPages = left; rightPages = right; this.at = at; fit(); return }
        if (at == this.at) return
        this.at = at
        place()
    }

    // How far the picture can slide per page, given where home sits in it:
    // the room to each side shared among that side's pages, at most half a
    // screen. A picture no wider than the screen stays still.
    private fun measure(bmp: Bitmap) {
        val f = Paging.frames(bmp.width, bmp.height, width.toFloat(), height.toFloat(), focus, spread, leftPages, rightPages)
        scale = f.scale; base = f.base; top = f.top; step = f.step
    }

    private fun place() {
        if (picture == null || width == 0) return
        matrix0.setScale(scale, scale)
        matrix0.postTranslate(base - at.coerceIn(-leftPages.toFloat(), rightPages.toFloat()) * step, top)
        imageMatrix = matrix0
        if (Build.VERSION.SDK_INT >= 33) input?.let { it.setLocalMatrix(matrix0); shader?.setInputShader("img", it) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = picture
        val s = shader
        if (Build.VERSION.SDK_INT < 33 || s == null || bmp == null || !running) { super.onDraw(canvas); return }
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.05f)
        last = now
        val f = feel
        val settle = if (sweep) maxOf(f.settle, 3f) else f.settle
        t = (t + dt) % 60f
        ripAge += dt
        val touched = ripAge < settle
        val covered = !allowed() || still()
        level = if (covered) maxOf(0f, level - dt / 0.3f) else minOf(1f, level + dt / 0.6f)
        if (level == 0f && covered || !f.always && !touched) {
            level = 0f
            running = false
            if (Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
            super.onDraw(canvas)
            if (covered && allowed() && f.always) rewait()
            return
        }
        val d = resources.displayMetrics.density
        // Whole waves per minute, so the loop at 60 s has no seam.
        val waves = (60f / f.pace).roundToInt().coerceAtLeast(1)
        s.setFloatUniform("flow", level * (if (f.always) f.flow else 0f), (2 * PI * waves / 60.0).toFloat(), (2 * PI * maxOf(1, waves / 3) / 60.0).toFloat())
        s.setFloatUniform("t", t)
        s.setFloatUniform("feel", f.slide * level, if (sweep) f.speed * 2.4f else f.speed, if (sweep) f.width * 1.6f else f.width, f.reach)
        s.setFloatUniform("settle", settle)
        s.setFloatUniform("sweep", if (sweep) 1f else 0f)
        s.setFloatUniform("unit", d)
        s.setFloatUniform("rip", if (sweep) 0f else ripX, if (sweep) height.toFloat() else ripY, ripAge)
        paint.shader = s
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        // The calm flow at about 30 frames a second; a touch at full rate.
        if (touched || level < 1f) {
            if (Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(REQUESTED_FRAME_RATE_CATEGORY_HIGH)
            postInvalidateOnAnimation()
        } else {
            if (Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(REQUESTED_FRAME_RATE_CATEGORY_LOW)
            postOnAnimationDelayed({ invalidate() }, 30)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fit()
    }

    // Fills the screen (centre-crop, or around focus), the same for the
    // still picture and the moving one.
    private fun fit() {
        val bmp = picture
        if (bmp == null) { scaleType = ScaleType.CENTER_CROP; input = null; return }
        if (width == 0 || height == 0) return
        scaleType = ScaleType.MATRIX
        measure(bmp)
        input = if (Build.VERSION.SDK_INT < 33) null else shader?.let { BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR } }
        place()
        post { resume() }
    }

    companion object {
        val GENTLE = Feel(always = true, flow = 5f, pace = 10f, slide = 8f, speed = 140f, width = 110f, reach = 120f, settle = 2.5f)
        val LIVELY = Feel(always = true, flow = 10f, pace = 6f, slide = 16f, speed = 220f, width = 160f, reach = 280f, settle = 3.5f)

        // Every line slips along itself (up and to the right, the way the
        // strands run), by a wave that travels along them; its strength
        // drifts slowly across the strands so no two places move alike.
        // A touch adds a slip that travels out from the finger (or, on
        // unlock, across the whole screen) and fades.
        const val AGSL = """
uniform shader img;
uniform float3 flow;
uniform float t;
uniform float unit;
uniform float3 rip;
uniform float4 feel;
uniform float settle;
uniform float sweep;

half4 main(float2 p) {
    float2 q = p / unit;
    float2 dir = float2(0.866, -0.5);
    float2 nrm = float2(0.5, 0.866);
    float u = dot(q, dir);
    float v = dot(q, nrm);
    float strength = 0.65 + 0.35 * sin(v * 0.013 + t * flow.z);
    float slip = flow.x * strength * sin(u * 0.034 + v * 0.006 - t * flow.y);

    float2 r = q - rip.xy / unit;
    float along = dot(r, dir);
    float across = dot(r, nrm);
    float age = rip.z;
    float d = (along - age * feel.y) / feel.z;
    float side = sweep > 0.5 ? 1.0 : exp(-abs(across) / feel.w) * exp(-max(0.0, -along) / feel.z);
    float ease = smoothstep(0.0, 0.35, age) * (1.0 - smoothstep(settle * 0.45, settle, age));
    slip += feel.x * exp(-d * d) * side * ease;
    return img.eval(p - dir * slip * unit);
}
"""
    }
}
