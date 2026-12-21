package app.ezcall.android

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat

/** Reuse rows across service updates so TalkBack keeps its focus. */
internal class PezhvakPanel(context: Context) : LinearLayout(context) {
    private val values = mutableMapOf<Int, TextView>()

    fun configure(labels: List<Int>, appearance: Int, ink: Int) = apply {
        orientation = VERTICAL
        val gap = (4 * resources.displayMetrics.density).toInt()
        for (label in labels) {
            val line = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(0, gap, 0, gap)
                ViewCompat.setScreenReaderFocusable(this, true)
            }
            fun field(end: Boolean) = TextView(context).apply {
                setTextAppearance(appearance)
                setTextColor(ink)
                gravity = if (end) Gravity.END else Gravity.START
                line.addView(this, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (end) marginStart = 2 * gap
                })
            }
            field(false).setText(label)
            values[label] = field(true)
            addView(line, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    fun show(label: Int, value: Int) {
        val field = values.getValue(label)
        if (field.tag == value) return
        field.tag = value
        field.setText(value)
    }
}
