package casa.cassidy.boldly

import android.view.View
import android.view.ViewGroup

// Layers' rule, read off the real views on the stage.
object LayersView {
    // The layers are what's above the first `base` children of the stage.
    fun owned(stage: ViewGroup, base: Int, x: Float, y: Float): Boolean =
        (stage.childCount - 1 downTo base).any { i -> Layers.owns(OfView(stage.getChildAt(i)), x, y) }

    private class OfView(val v: View) : Layers.Node {
        override val shown get() = v.visibility == View.VISIBLE && v.alpha > 0f
        override val takes get() = v.isClickable || v.isLongClickable || v.hasOnClickListeners()
        override fun has(x: Float, y: Float) = x >= v.left + v.translationX && x < v.right + v.translationX && y >= v.top + v.translationY && y < v.bottom + v.translationY
        override fun kids(x: Float, y: Float): List<Pair<Layers.Node, Pair<Float, Float>>> {
            val g = v as? ViewGroup ?: return emptyList()
            val lx = x - v.left - v.translationX + v.scrollX
            val ly = y - v.top - v.translationY + v.scrollY
            return (g.childCount - 1 downTo 0).map { OfView(g.getChildAt(it)) to (lx to ly) }
        }
    }
}
