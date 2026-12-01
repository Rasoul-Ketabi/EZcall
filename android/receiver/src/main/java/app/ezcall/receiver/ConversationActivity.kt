package app.ezcall.receiver

import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import app.ezcall.android.PairKey
import app.ezcall.android.Wire
import app.ezcall.android.phoneClockContext
import com.google.android.material.R as M
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

internal class ConversationActivity : AppCompatActivity() {
    private val state get() = ReceiverState
    private var address: String? = null
    private var copiedFromAlert = false
    private var submittedScheduleBody: String? = null
    private var openedThread: String? = null
    private var seenThreadMessages = emptySet<String>()
    private var contactName: String? = null
    private var requestedMessage: String? = null
    private lateinit var toolbar: MaterialToolbar
    private lateinit var recipient: AutoCompleteTextView
    private lateinit var recipientField: TextInputLayout
    private lateinit var composer: TextInputEditText
    private lateinit var messageField: TextInputLayout
    private lateinit var send: MaterialButton
    private lateinit var simPicker: SimPicker
    private lateinit var availability: TextView
    private lateinit var scroll: ScrollView
    private lateinit var bubbles: LinearLayout
    private lateinit var empty: LinearLayout
    private var lastRows: List<Pair<ReceivedSms, String?>>? = null
    private var historyPage = 0
    private var lastRange: Pair<Int, Int>? = null
    private var lastContacts: List<ReceivedContact>? = null
    private var lastClock24Hour: Boolean? = null
    private var lastStars = emptySet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ReceiverService.current == null) {
            state.paired = PairKey(this).exists()
            if (state.paired) {
                state.data = ReceiverVault(this).load()
                if (ReceiverService.hasNearby(this)) ReceiverService.start(this)
            }
        }
        if (!state.paired) { finish(); return }
        address = savedInstanceState?.getString("address") ?: intent.getStringExtra("address")
        historyPage = savedInstanceState?.getInt("historyPage") ?: 0
        contactName = savedInstanceState?.getString("contactName") ?: intent.getStringExtra("name")
        requestedMessage = if (savedInstanceState == null) intent.getStringExtra("messageID")
            else savedInstanceState.getString("messageID")
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.isNavigationBarContrastEnforced = false
        val root = column().apply { setBackgroundColor(tone(M.attr.colorSurface)) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            val side = dp(((resources.configuration.screenWidthDp - 600) / 2).coerceAtLeast(0))
            view.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        toolbar = MaterialToolbar(this).apply {
            setNavigationIcon(R.drawable.receiver_back)
            setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
            setNavigationOnClickListener { finish() }
        }
        toolbar.menu.add(R.string.sms_options).setOnMenuItemClickListener { showThreadActions(); true }
        root.addView(toolbar)
        recipientField = TextInputLayout(this, null, M.attr.textInputOutlinedStyle).apply {
            hint = getString(R.string.r_recipient)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        recipient = MaterialAutoCompleteTextView(recipientField.context).apply {
            threshold = 1
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            imeOptions = EditorInfo.IME_ACTION_NEXT
            minHeight = dp(48)
            background = null
            setPaddingRelative(dp(14), dp(12), dp(14), dp(12))
            setText(savedInstanceState?.getString("recipient"))
            setOnItemClickListener { adapterView, _, position, _ ->
                val contact = adapterView.getItemAtPosition(position) as ContactNumber
                address = contact.number
                contactName = contact.name.takeIf(String::isNotBlank)
                setText(contact.number, false)
                render()
                composer.requestFocus()
                getSystemService(InputMethodManager::class.java).showSoftInput(composer, InputMethodManager.SHOW_IMPLICIT)
            }
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_NEXT) false
                else {
                    dismissDropDown()
                    composer.requestFocus()
                    true
                }
            }
        }
        recipientField.addView(recipient)
        root.addView(recipientField, margins(-1, -2).apply { topMargin = dp(8) })
        bubbles = column().apply {
            gravity = Gravity.BOTTOM
            setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        empty = column().apply {
            gravity = Gravity.CENTER
            setPaddingRelative(dp(24), dp(12), dp(24), dp(12))
            addView(TextView(this@ConversationActivity).apply {
                id = android.R.id.title
                setTextAppearance(R.style.TextAppearance_ezcall_TitleMedium)
                setTextColor(tone(M.attr.colorOnSurface))
                gravity = Gravity.CENTER
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addView(TextView(this@ConversationActivity).apply {
                id = android.R.id.summary
                setTextAppearance(R.style.TextAppearance_ezcall_BodyMedium)
                setTextColor(tone(M.attr.colorOnSurfaceVariant))
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column().apply {
                gravity = Gravity.BOTTOM
                addView(empty, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(bubbles, LinearLayout.LayoutParams(-1, -2))
            })
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        availability = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextAppearance(R.style.TextAppearance_ezcall_BodyMedium)
            setTextColor(tone(M.attr.colorOnSurfaceVariant))
            background = bubble(M.attr.colorSurfaceContainerLow)
            setPaddingRelative(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(availability, margins(-1, -2))
        simPicker = SimPicker(this, calls = false, changed = ::updateSend).apply {
            selected = savedInstanceState?.getInt("sim", -1)?.takeIf { it >= 0 }
        }
        root.addView(simPicker, margins(-1, -2))
        val stacked = resources.configuration.fontScale >= 1.3f || resources.configuration.screenWidthDp < 360
        val bar = LinearLayout(this).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPaddingRelative(dp(16), dp(8), dp(16), dp(12))
        }
        messageField = TextInputLayout(this).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
        }
        composer = TextInputEditText(messageField.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
            minHeight = dp(48)
            background = bubble(M.attr.colorSurfaceContainer)
            hint = getString(R.string.r_text_message)
            setPaddingRelative(dp(14), dp(12), dp(14), dp(12))
            setText(savedInstanceState?.getString("draft") ?: intent.getStringExtra("draft").orEmpty())
            setSelection(length())
        }
        messageField.addView(composer)
        bar.addView(messageField, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        send = MaterialButton(this).apply {
            contentDescription = getString(R.string.r_send)
            tooltipText = contentDescription
            setIconResource(R.drawable.receiver_send)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconPadding = 0
            setPadding(0, 0, 0, 0)
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(24)
            iconTint = ColorStateList.valueOf(tone(M.attr.colorOnPrimary))
            minHeight = dp(48)
            isAllCaps = false
            setOnClickListener { submit() }
        }
        bar.addView(send, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            if (stacked) topMargin = dp(4) else marginStart = dp(8)
        })
        root.addView(bar)
        setContentView(root)
        composer.doAfterTextChanged { messageField.error = null; updateSend() }
        recipient.doAfterTextChanged { recipientField.error = null; updateSend() }
        val savedScroll = savedInstanceState?.getInt("historyScroll")?.takeIf { requestedMessage == null }
        render()
        if (savedScroll != null) scroll.post { scroll.scrollTo(0, savedScroll) }
    }

    override fun onStart() {
        super.onStart()
        if (::send.isInitialized) {
            state.listeners.add(::render)
            render()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || copiedFromAlert || !intent.getBooleanExtra("copySmsCode", false)) return
        copiedFromAlert = true
        val id = intent.getStringExtra("messageID")
        val sms = state.data.messages.firstOrNull { it.id == id } ?: return
        if (conversationKey(sms.address, state.data.country) in state.data.smsLocal.blocked) return
        smsCode(sms.body)?.let { copySms(it, sensitive = true) }
    }

    override fun onStop() { state.listeners.remove(::render); super.onStop() }

    override fun onPostResume() {
        super.onPostResume()
        presentRingingCall()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::composer.isInitialized) return
        outState.putString("address", address)
        outState.putString("contactName", contactName)
        outState.putString("recipient", recipient.text.toString())
        outState.putString("draft", composer.text?.toString().orEmpty())
        outState.putString("messageID", requestedMessage)
        outState.putInt("historyScroll", scroll.scrollY)
        outState.putInt("historyPage", historyPage)
        simPicker.selected?.let { outState.putInt("sim", it) }
    }

    private inner class ContactNumber(val name: String, val number: String) {
        override fun toString() = if (name.isBlank()) number else "$name  ${receiverNumberDisplay(number)}"
    }

    private fun chooseSmsAction(title: Int, actions: List<Pair<Int, () -> Unit>>) {
        if (actions.isEmpty()) return
        MaterialAlertDialogBuilder(this).setTitle(title)
            .setItems(actions.map { getString(it.first) }.toTypedArray()) { _, index -> actions[index].second() }
            .show()
    }

    private fun showThreadActions() {
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        address?.let { destination ->
            val key = conversationKey(destination, state.data.country)
            val local = state.data.smsLocal
            val ids = state.data.messages.filter { conversationKey(it.address, state.data.country) == key }
                .mapTo(mutableSetOf()) { it.id }
            actions += R.string.sms_mark_read to { markSmsLocal(ids, true) }
            actions += R.string.sms_mark_unread to { markSmsLocal(ids, false) }
            actions += (if (key in local.muted) R.string.sms_unmute else R.string.sms_mute) to {
                changeSmsLocal { it.copy(muted = if (key in it.muted) it.muted - key else it.muted + key) }
            }
            actions += (if (key in local.blocked) R.string.sms_unblock else R.string.sms_block) to {
                if (key in local.blocked) changeSmsLocal { it.copy(blocked = it.blocked - key) }
                else MaterialAlertDialogBuilder(this).setMessage(R.string.sms_block_local)
                    .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.sms_block) { _, _ ->
                        changeSmsLocal { it.copy(blocked = it.blocked + key) }
                    }.show()
            }
            actions += R.string.sms_folder to { chooseSmsFolder(key) }
        }
        if (state.canScheduleSms && !state.scheduleBusy) actions += R.string.sms_schedule to { chooseScheduleTime() }
        chooseSmsAction(R.string.sms_options, actions)
    }

    private fun showMessageActions(sms: ReceivedSms) {
        val local = state.data.smsLocal
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        actions += android.R.string.copy to { copySms(sms.body, sensitive = smsCode(sms.body) != null) }
        actions += R.string.sms_forward to {
            startActivity(android.content.Intent(this, ConversationActivity::class.java).putExtra("draft", sms.body))
        }
        if (sms.direction == "in") actions += (if (local.unread(sms)) R.string.sms_mark_read else R.string.sms_mark_unread) to {
            markSmsLocal(setOf(sms.id), local.unread(sms))
        }
        if (state.data.messages.any { it.id == sms.id }) {
            actions += (if (sms.id in local.starred) R.string.sms_unstar else R.string.sms_star) to {
                changeSmsLocal { it.copy(starred = if (sms.id in it.starred) it.starred - sms.id else it.starred + sms.id) }
            }
            actions += R.string.sms_delete to {
                MaterialAlertDialogBuilder(this).setMessage(R.string.sms_delete_local)
                    .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.sms_delete) { _, _ ->
                        changeSmsLocal { it.deleting(setOf(sms.id)) }
                    }.show()
            }
        }
        chooseSmsAction(R.string.sms_options, actions)
    }

    private fun chooseSmsFolder(key: String) {
        val local = state.data.smsLocal
        val folders = local.folders.values.distinct().sorted()
        val labels = listOf(getString(R.string.sms_inbox)) + folders + getString(R.string.sms_new_folder)
        MaterialAlertDialogBuilder(this).setTitle(R.string.sms_folder).setItems(labels.toTypedArray()) { _, index ->
            when (index) {
                0 -> changeSmsLocal { it.copy(folders = it.folders - key) }
                labels.lastIndex -> {
                    val field = TextInputEditText(this).apply { hint = getString(R.string.sms_folder); maxLines = 1 }
                    MaterialAlertDialogBuilder(this).setTitle(R.string.sms_new_folder).setView(field)
                        .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ ->
                            val name = field.text?.toString()?.trim()?.take(40).orEmpty()
                            if (name.isNotBlank()) {
                                changeSmsLocal { it.copy(folders = it.folders + (key to name)) }
                            }
                        }.show()
                }
                else -> changeSmsLocal { it.copy(folders = it.folders + (key to folders[index - 1])) }
            }
        }.show()
    }

    private fun chooseScheduleTime() {
        val number = smsRecipient(address ?: recipient.text.toString())
        val body = composer.text?.toString().orEmpty()
        if (number == null) { recipientField.error = getString(R.string.r_enter_number); return }
        if (!Wire.validSmsBody(body)) { messageField.error = getString(R.string.r_validation_max); return }
        if (conversationKey(number, state.data.country) in state.data.smsLocal.blocked || !simPicker.canUse) return
        val calendar = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, 10) }
        val picker = android.app.DatePickerDialog(this, { _, year, month, day ->
            android.app.TimePickerDialog(this, { _, hour, minute ->
                calendar.clear()
                calendar.set(year, month, day, hour, minute)
                if (calendar.timeInMillis <= System.currentTimeMillis() + 5_000) {
                    messageField.error = getString(R.string.sms_future_time)
                } else if (ReceiverService.current?.scheduleSms(number, body, calendar.timeInMillis, simPicker.request) == true) {
                    submittedScheduleBody = body
                    messageField.error = null
                } else messageField.error = getString(R.string.r_sms_unavailable)
            }, calendar.get(java.util.Calendar.HOUR_OF_DAY), calendar.get(java.util.Calendar.MINUTE),
                DateFormat.is24HourFormat(phoneClockContext())).show()
        }, calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH), calendar.get(java.util.Calendar.DAY_OF_MONTH))
        picker.datePicker.minDate = System.currentTimeMillis()
        picker.datePicker.maxDate = System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000
        MaterialAlertDialogBuilder(this).setMessage(R.string.sms_schedule_delay)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ -> picker.show() }.show()
    }

    private fun submit() {
        val number = smsRecipient(address ?: recipient.text.toString())
        val body = composer.text?.toString().orEmpty()
        when {
            number == null -> recipientField.error = getString(R.string.r_enter_number)
            !Wire.validSmsBody(body) -> messageField.error = getString(R.string.r_validation_max)
            simPicker.canUse && ReceiverService.current?.sendSms(number, body, simPicker.request) == true -> {
                address = number
                historyPage = 0
                composer.text?.clear()
                render()
                scroll.post { scroll.scrollTo(0, bubbles.height) }
            }
            else -> messageField.error = getString(R.string.r_sms_unavailable)
        }
    }

    private fun updateSend() {
        simPicker.render(state.connected && state.canSendSms && !state.pendingSms)
        send.isEnabled = state.connected && state.canSendSms && !state.pendingSms && !composer.text.isNullOrBlank() &&
            simPicker.canUse && (address ?: recipient.text.toString()).isNotBlank() &&
            (address == null || smsRecipient(address.orEmpty()) != null &&
                conversationKey(address.orEmpty(), state.data.country) !in state.data.smsLocal.blocked)
    }

    private fun render() {
        if (!state.paired) { finish(); return }
        submittedScheduleBody?.takeIf { !state.scheduleBusy }?.let { body ->
            val result = state.scheduleCreated
            if (result == true && composer.text?.toString() == body) composer.text?.clear()
            if (result == true) {
                android.widget.Toast.makeText(this, R.string.sms_schedule_saved, android.widget.Toast.LENGTH_SHORT).show()
            } else messageField.error = getString(if (result == false) R.string.sms_schedule_failed else R.string.sms_schedule_uncertain)
            submittedScheduleBody = null
        }
        presentRingingCall()
        val target = address
        recipientField.visibility = if (target == null) View.VISIBLE else View.GONE
        val name = target?.let { contactName ?: state.data.name(it, getString(R.string.r_unknown)) }
        toolbar.title = when {
            name == null -> getString(R.string.r_new_sms)
            name == target -> receiverNumberDisplay(name)
            else -> name
        }
        toolbar.subtitle = target?.let {
            if (it == name || it.isBlank()) getString(R.string.r_sms_via_sender)
            else "${receiverNumberDisplay(it)} · ${getString(R.string.r_sms_via_sender)}"
        }
        if (target == null && lastContacts !== state.data.contacts) {
            lastContacts = state.data.contacts
            val numbers = state.data.contacts.flatMap { contact -> contact.numbers.map { ContactNumber(contact.name, it) } }
            recipient.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, numbers))
        }
        val reason = when {
            target != null && conversationKey(target, state.data.country) in state.data.smsLocal.blocked -> R.string.sms_blocked
            !state.connected -> R.string.r_sender_disconnected
            !state.canSendSms -> R.string.r_sms_needs_permission
            target != null && smsRecipient(target) == null -> R.string.r_read_only_sender
            state.pendingSms -> R.string.r_sending
            else -> 0
        }
        availability.visibility = if (reason == 0) View.GONE else View.VISIBLE
        if (reason != 0 && availability.text != getString(reason)) availability.setText(reason)
        updateSend()
        val key = target?.let { conversationKey(it, state.data.country) }
        if (openedThread != key) {
            openedThread = key
            seenThreadMessages = emptySet()
        }
        if (key != null && key !in state.data.smsLocal.blocked) {
            val ids = state.data.messages.asSequence().filter {
                it.direction == "in" && conversationKey(it.address, state.data.country) == key
            }.map { it.id }.toSet()
            val arrived = ids - seenThreadMessages
            seenThreadMessages = ids
            if (arrived.isNotEmpty()) composer.post { markSmsLocal(arrived, read = true, manual = false) }
        }
        val messages = state.visibleMessages().filter { key != null && conversationKey(it.address, state.data.country) == key }
        val lastPage = (messages.size - 1).coerceAtLeast(0) / 100
        val linkedRow = requestedMessage?.let { id -> messages.indexOfFirst { it.id == id } } ?: -1
        historyPage = if (linkedRow >= 0) linkedRow / 100 else historyPage.coerceIn(0, lastPage)
        val range = historyPage to lastPage
        val rows = messages.drop(historyPage * 100).take(100).asReversed()
            .map { sms -> sms to state.attempts.find { it.sms.id == sms.id || it.syncedID == sms.id }?.detail }
        empty.findViewById<TextView>(android.R.id.title).setText(
            if (target == null) R.string.r_compose_empty else R.string.r_conversation_empty)
        empty.findViewById<TextView>(android.R.id.summary).setText(
            if (target == null) R.string.r_compose_empty_detail else R.string.r_conversation_empty_detail)
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        val clockContext = phoneClockContext()
        val use24HourClock = DateFormat.is24HourFormat(clockContext)
        if (lastRows == rows && lastClock24Hour == use24HourClock && lastRange == range && lastStars == state.data.smsLocal.starred) return
        lastStars = state.data.smsLocal.starred
        lastClock24Hour = use24HourClock
        lastRange = range
        val atBottom = lastRows == null || !scroll.canScrollVertically(1)
        lastRows = rows
        bubbles.removeAllViews()
        if (historyPage < lastPage) addHistoryButton(R.string.ez_sms_older, 1)
        var requestedRow: View? = null
        var previous = 0L
        for ((sms, detail) in rows) {
            if (sms.date > 0 && (previous <= 0 || sms.date - previous >= 30 * DateUtils.MINUTE_IN_MILLIS)) {
                bubbles.addView(TextView(this).apply {
                    setTextAppearance(R.style.TextAppearance_ezcall_LabelMedium)
                    setTextColor(tone(M.attr.colorOnSurfaceVariant))
                    gravity = Gravity.CENTER
                    text = DateUtils.formatDateTime(clockContext, sms.date,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
                    setPadding(0, dp(8), 0, dp(8))
                }, LinearLayout.LayoutParams(-1, -2))
            }
            previous = sms.date
            val outgoing = sms.direction == "out"
            val side = if (outgoing) Gravity.END else Gravity.START
            val box = column().apply {
                gravity = side
                setPaddingRelative(if (outgoing) dp(36) else 0, dp(6), if (outgoing) 0 else dp(36), dp(6))
            }
            val textBubble = TextView(this).apply {
                setTextAppearance(R.style.TextAppearance_ezcall_BodyLarge)
                setTextColor(tone(if (outgoing) M.attr.colorOnPrimaryContainer else M.attr.colorOnSurface))
                background = bubble(if (outgoing) M.attr.colorPrimaryContainer else M.attr.colorSurfaceContainerHigh)
                setPadding(dp(14), dp(9), dp(14), dp(9))
                text = sms.body
                setTextIsSelectable(true)
            }
            val options = androidx.appcompat.widget.AppCompatImageButton(this, null, androidx.appcompat.R.attr.actionOverflowButtonStyle).apply {
                setImageResource(androidx.appcompat.R.drawable.abc_ic_menu_overflow_material)
                imageTintList = ColorStateList.valueOf(tone(M.attr.colorOnSurfaceVariant))
                contentDescription = getString(R.string.sms_options)
                tooltipText = contentDescription
                setOnClickListener { showMessageActions(sms) }
            }
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val buttonSize = LinearLayout.LayoutParams(dp(48), dp(48))
                if (outgoing) addView(options, buttonSize)
                addView(textBubble, LinearLayout.LayoutParams(-2, -2, 1f))
                if (!outgoing) addView(options, buttonSize)
            }, LinearLayout.LayoutParams(-2, -2))
            smsCode(sms.body)?.takeIf { sms.direction == "in" }?.let { code ->
                box.addView(MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
                    setText(R.string.sms_copy_code)
                    isAllCaps = false
                    minHeight = dp(48)
                    setOnClickListener { copySms(code, sensitive = true) }
                }, LinearLayout.LayoutParams(-2, -2))
            }
            if (sms.id in state.data.smsLocal.starred) box.addView(TextView(this).apply {
                setText(R.string.sms_starred)
                setTextAppearance(R.style.TextAppearance_ezcall_LabelSmall)
            }, LinearLayout.LayoutParams(-2, -2))
            if (detail != null) box.addView(TextView(this).apply {
                setTextAppearance(R.style.TextAppearance_ezcall_LabelSmall)
                val normal = detail == "SMS sent." || detail == "Sending SMS…" || detail == SMS_CHECKING
                setTextColor(tone(if (normal) M.attr.colorOnSurfaceVariant else androidx.appcompat.R.attr.colorError))
                text = receiverNotice(detail)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = side; topMargin = dp(2) })
            bubbles.addView(box)
            if (sms.id == requestedMessage) requestedRow = box
        }
        if (historyPage > 0) addHistoryButton(R.string.ez_sms_newer, -1)
        if (requestedRow != null) {
            requestedMessage = null
            scroll.post { scroll.scrollTo(0, bubbles.top + requestedRow.top) }
        } else if (atBottom) scroll.post { scroll.scrollTo(0, bubbles.height) }
    }

    private fun addHistoryButton(title: Int, step: Int) {
        bubbles.addView(MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
            setText(title)
            isAllCaps = false
            setOnClickListener {
                historyPage += step
                render()
                scroll.post { scroll.scrollTo(0, if (step == 1) bubbles.height else 0) }
            }
        })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun tone(attr: Int) = MaterialColors.getColor(this, attr, 0)
    private fun bubble(attr: Int) = GradientDrawable().apply { setColor(tone(attr)); cornerRadius = dp(22).toFloat() }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun margins(width: Int, height: Int) = LinearLayout.LayoutParams(width, height).apply {
        marginStart = dp(16); marginEnd = dp(16)
    }
}
