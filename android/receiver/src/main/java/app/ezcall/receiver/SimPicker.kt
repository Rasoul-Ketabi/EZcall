package app.ezcall.receiver

import android.content.Context
import android.view.View
import app.ezcall.android.SimRoutes
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal class SimPicker(context: Context, private val calls: Boolean, private val changed: () -> Unit) :
    MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) {
    var selected: Int? = null
    val request: Int? get() = selected ?: ReceiverState.simRoutes?.default(calls)
    val canUse: Boolean get() {
        val routes = ReceiverState.simRoutes
        val id = request
        return if (id == null) (routes?.available(calls)?.size ?: 0) < 2
        else routes?.available(calls)?.any { it.id == id } == true
    }

    init {
        isAllCaps = false
        setOnClickListener { open() }
    }

    fun render(ready: Boolean) {
        val routes = ReceiverState.simRoutes
        val available = routes?.available(calls).orEmpty()
        visibility = if (routes == null && selected == null) View.GONE else View.VISIBLE
        val label = available.firstOrNull { it.id == request }?.label ?: context.getString(when {
            request != null -> R.string.ez_sim_unavailable
            !canUse -> R.string.ez_sim_choose
            else -> R.string.ez_sim_system
        })
        text = context.getString(R.string.ez_sim_current, label)
        isEnabled = ready && available.isNotEmpty() && (available.size > 1 || available.single().id != request)
    }

    private fun open() {
        val routes: SimRoutes = ReceiverState.simRoutes ?: return
        val available = routes.available(calls)
        val choices = listOf(context.getString(R.string.ez_sim_default)) + available.map { it.label }
        val checked = if (selected == null) 0 else available.indexOfFirst { it.id == selected }.let { if (it < 0) -1 else it + 1 }
        MaterialAlertDialogBuilder(context).setTitle(R.string.ez_sim_choose)
            .setSingleChoiceItems(choices.toTypedArray(), checked) { dialog, which ->
                selected = available.getOrNull(which - 1)?.id
                dialog.dismiss()
                changed()
            }.setNegativeButton(R.string.ez_cancel, null).show()
    }
}
