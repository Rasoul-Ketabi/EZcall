package app.ezcall.receiver

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.R as MaterialR
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

internal fun ReceivedContact.matches(query: String): Boolean {
    if (query.isBlank() || name.contains(query, ignoreCase = true)) return true
    val digits = normalizedNumber(query).filter(Char::isDigit)
    return numbers.any { it.contains(query, ignoreCase = true) ||
        (digits.isNotEmpty() && query.all { it.isDigit() || it in "+-(). " } &&
            normalizedNumber(it).filter(Char::isDigit).contains(digits)) }
}

internal fun Context.contactField(label: String, type: Int) =
    TextInputLayout(this, null, MaterialR.attr.textInputOutlinedStyle).apply {
        hint = label
        addView(TextInputEditText(context).apply { inputType = type })
    }

internal fun AppCompatActivity.editReceiverContact(contact: ReceivedContact?) {
    val name = contactField(getString(R.string.r_contact_name), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    name.editText?.setText(contact?.name.orEmpty())
    val phones = contactField(getString(R.string.r_contact_numbers), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
    phones.helperText = getString(R.string.r_contact_one_per_line)
    phones.editText?.apply {
        textDirection = View.TEXT_DIRECTION_LTR
        minLines = 2
        setText(contact?.numbers?.joinToString("\n").orEmpty())
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val padding = (24 * resources.displayMetrics.density).toInt()
        setPaddingRelative(padding, padding / 2, padding, 0)
        addView(name)
        addView(phones)
    }
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(if (contact == null) R.string.r_contact_add else R.string.r_contact_edit)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.ez_cancel, null)
        .setPositiveButton(R.string.r_contact_save, null).create()
    dialog.setOnShowListener {
        val save = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
        val cancel = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)
        save.setOnClickListener {
            val service = ReceiverService.current
            val numbers = phones.editText?.text.toString().lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            if (service == null || !ReceiverState.canWriteContacts) {
                phones.error = getString(R.string.r_contact_denied)
            } else if (numbers.isEmpty()) {
                phones.error = getString(R.string.r_contact_invalid)
            } else {
                phones.error = null
                save.isEnabled = false
                cancel.isEnabled = false
                dialog.setCancelable(false)
                service.saveContact(contact, name.editText?.text.toString(), numbers) { status ->
                    if (!dialog.isShowing || isDestroyed) return@saveContact
                    if (status == "saved") dialog.dismiss()
                    else {
                        phones.error = getString(when (status) {
                            "invalid" -> R.string.r_contact_invalid
                            "duplicate" -> R.string.r_contact_duplicate
                            "denied" -> R.string.r_contact_denied
                            "read_only" -> R.string.r_contact_read_only
                            "stale" -> R.string.r_contact_stale
                            "unconfirmed" -> R.string.r_contact_unconfirmed
                            else -> R.string.r_contact_failed
                        })
                        save.isEnabled = status !in setOf("stale", "read_only")
                        cancel.isEnabled = true
                        dialog.setCancelable(true)
                    }
                }
            }
        }
    }
    dialog.show()
}
