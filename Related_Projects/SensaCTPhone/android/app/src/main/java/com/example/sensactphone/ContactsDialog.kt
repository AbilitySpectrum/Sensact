package com.example.sensactphone

import android.app.Activity
import android.app.Dialog
import android.os.CancellationSignal
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import kotlin.concurrent.thread

/** A read-only view of the phone numbers already saved on this device. */
class ContactsDialog(
    private val activity: Activity,
    private val placeCall: (String) -> Boolean
) {
    private data class ContactNumber(val name: String, val number: String, val label: String) {
        val digits = PhoneNumberUtils.replaceUnicodeDigits(number).filter(Char::isDigit)
        val description = if (label.isBlank()) number else "$label · $number"
    }

    private val dialog = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar)
    private val loading = CancellationSignal()
    private var contacts: List<ContactNumber>? = null
    private var confirmation: Dialog? = null
    private lateinit var search: EditText
    private lateinit var status: TextView
    private val adapter = object : ArrayAdapter<ContactNumber>(activity, android.R.layout.simple_list_item_1) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? TextView ?: TextView(context).apply {
                textSize = 20f
                setTextColor(Ui.navy)
                minHeight = Ui.dp(context, 80)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12))
            }
            val contact = requireNotNull(getItem(position))
            row.text = "${contact.name}\n${contact.description}"
            return row
        }
    }

    val isShowing: Boolean
        get() = dialog.isShowing

    fun show() {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 18), Ui.dp(context, 12), Ui.dp(context, 18), Ui.dp(context, 12))
            setBackgroundColor(Ui.background)
            isFocusableInTouchMode = true
        }
        Ui.text(content, "Contacts", 30f, true).isAccessibilityHeading = true
        search = EditText(activity).apply {
            hint = "Search by name or number"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            maxLines = 1
            minHeight = Ui.dp(context, 56)
            textSize = 19f
            isEnabled = false
        }
        content.addView(search, LinearLayout.LayoutParams(-1, -2))
        Ui.button(content, "Close contacts") { dismiss() }
        status = Ui.notice(content, "Loading contacts…").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        val list = ListView(activity).apply {
            adapter = this@ContactsDialog.adapter
            setOnItemClickListener { _, _, position, _ ->
                this@ContactsDialog.adapter.getItem(position)?.let { confirmCall(it) }
            }
        }
        content.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        search.doAfterTextChanged { updateResults() }

        dialog.setContentView(content)
        dialog.setOnDismissListener {
            loading.cancel()
            confirmation?.dismiss()
            contacts = null
            adapter.clear()
        }
        content.requestFocus()
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            )
        }

        thread(name = "SensaCT contacts") {
            val entries = try {
                readNumbers()
            } catch (_: RuntimeException) {
                null
            }
            activity.runOnUiThread {
                if (loading.isCanceled || !dialog.isShowing) return@runOnUiThread
                contacts = entries
                if (entries == null) {
                    status.text = "Unable to load contacts. Check the app's Contacts permission and try again."
                } else {
                    search.isEnabled = entries.isNotEmpty()
                    updateResults()
                }
            }
        }
    }

    fun dismiss() {
        confirmation?.dismiss()
        dialog.dismiss()
    }

    private fun readNumbers(): List<ContactNumber>? {
        val columns = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.CONTACT_ID)
        val sort = "${Phone.SORT_KEY_PRIMARY} ASC, ${Phone.IS_SUPER_PRIMARY} DESC"
        return activity.contentResolver.query(Phone.CONTENT_URI, columns, null, null, sort, loading)?.use { cursor ->
            val numbers = mutableListOf<ContactNumber>()
            val seen = mutableSetOf<Pair<Long, String>>()
            while (cursor.moveToNext()) {
                val number = cursor.getString(1)?.trim().orEmpty()
                if (number.isBlank()) continue
                val key = cursor.getLong(4) to number
                if (!seen.add(key)) continue
                val name = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: "Unnamed contact"
                val label = Phone.getTypeLabel(activity.resources, cursor.getInt(2), cursor.getString(3))
                numbers.add(ContactNumber(name, number, label.toString()))
            }
            numbers
        }
    }

    private fun updateResults() {
        val all = contacts ?: return
        val query = search.text.toString().trim()
        val digits = PhoneNumberUtils.replaceUnicodeDigits(query).filter(Char::isDigit)
        val matchesNumber = digits.isNotEmpty() && query.all {
            it.isDigit() || it.isWhitespace() || it in "+()-."
        }
        val results = all.filter {
            it.name.contains(query, ignoreCase = true) || (matchesNumber && it.digits.contains(digits))
        }
        adapter.setNotifyOnChange(false)
        adapter.clear()
        adapter.addAll(results)
        adapter.notifyDataSetChanged()
        status.text = when {
            all.isEmpty() -> "No contacts with phone numbers are saved on this phone."
            results.isEmpty() -> "No matching contacts."
            else -> ""
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun confirmCall(contact: ContactNumber) {
        activity.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(search.windowToken, 0)
        confirmation?.dismiss()
        val prompt = Dialog(activity, android.R.style.Theme_Material_Light_Dialog)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 18), Ui.dp(context, 12), Ui.dp(context, 18), Ui.dp(context, 12))
        }
        Ui.text(content, contact.name, 26f, true).isAccessibilityHeading = true
        Ui.text(content, contact.description, 20f)
        Ui.patientButton(content, "Call", Ui.teal) {
            if (placeCall(contact.number)) dismiss()
        }
        Ui.button(content, "Back to contacts") { prompt.dismiss() }
        prompt.setContentView(ScrollView(activity).apply { addView(content) })
        confirmation = prompt
        prompt.setOnDismissListener {
            if (confirmation === prompt) confirmation = null
        }
        prompt.show()
    }
}
