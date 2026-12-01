package app.ezcall.android

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun Context.showCallKeypad(title: Int, onDigit: (Char) -> Unit) {
    val inset = (16 * resources.displayMetrics.density).toInt()
    val keypad = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(inset, inset, inset, 0)
    }
    for (digits in listOf("123", "456", "789", "*0#")) {
        val row = LinearLayout(this)
        for (digit in digits) row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            .apply {
                text = digit.toString()
                minHeight = (48 * resources.displayMetrics.density).toInt()
                setOnClickListener { onDigit(digit) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = inset / 4
                marginEnd = inset / 4
            })
        keypad.addView(row)
    }
    MaterialAlertDialogBuilder(this).setTitle(title).setView(keypad)
        .setPositiveButton(android.R.string.ok, null).show()
}
