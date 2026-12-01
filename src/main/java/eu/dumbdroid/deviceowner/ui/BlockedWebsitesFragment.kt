package eu.dumbdroid.deviceowner.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Paint
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.DomainBlocklist
import eu.dumbdroid.deviceowner.policy.WebsiteBlocklistController
import eu.dumbdroid.deviceowner.policy.WebsiteEntry
import eu.dumbdroid.deviceowner.policy.WebsiteInputError
import eu.dumbdroid.deviceowner.policy.WebsiteInputException

class BlockedWebsitesFragment : Fragment(R.layout.fragment_blocked_websites) {
    private lateinit var backend: DomainBlocklist
    private lateinit var controller: WebsiteBlocklistController
    private var addDialog: AlertDialog? = null
    private var blockDialog: AlertDialog? = null
    private var permanentDialog: AlertDialog? = null
    private var entries = emptyList<WebsiteEntry>()
    private var focusedAddress: String? = null
    private var focusAdd = true
    private var restoringFocus = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = DomainBlocklist(requireContext())
        controller = WebsiteBlocklistController(backend)
        focusedAddress = savedInstanceState?.getString("address")
        focusAdd = savedInstanceState?.getBoolean("add") ?: true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.requireViewById<View>(R.id.website_scroll).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            defaultFocusHighlightEnabled = false
        }
        view.requireViewById<Button>(R.id.add_website_button).apply {
            setOnClickListener { showAddDialog() }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && !restoringFocus) focusAdd = true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh(scrollToTop: Boolean = false) {
        val root = view ?: return
        val rows = root.requireViewById<LinearLayout>(R.id.website_rows)
        val add = root.requireViewById<Button>(R.id.add_website_button)
        restoringFocus = true
        rows.removeAllViews()
        add.isEnabled = false
        val error = if (!backend.available) R.string.blocked_domains_update_required else try {
            entries = controller.entries()
            null
        } catch (_: Exception) {
            R.string.blocked_domains_read_failed
        }
        if (error != null) {
            rows.addView(TextView(requireContext()).apply { setText(error) })
            restoringFocus = false
            return
        }
        add.isEnabled = true
        val controls = entries.map { entry ->
            val row = layoutInflater.inflate(R.layout.item_website, rows, false)
            val checkbox = row.requireViewById<CheckBox>(R.id.website_checkbox)
            val permanentLabel = row.requireViewById<TextView>(R.id.permanent_website_label)
            val control: View
            if (entry.permanent) {
                checkbox.visibility = View.GONE
                permanentLabel.apply {
                    visibility = View.VISIBLE
                    text = entry.address
                    paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    contentDescription = getString(R.string.blocked_domains_permanent_description, entry.address)
                }
                // Read-only focus allows d-pad users to scroll through and read locked addresses.
                control = permanentLabel
            } else {
                checkbox.text = entry.address
                checkbox.isChecked = entry.blocked
                checkbox.setOnClickListener {
                    focusedAddress = entry.address
                    focusAdd = false
                    // CheckBox toggles before onClick; opening/cancelling the chooser must not
                    // change the displayed checkmark or the underlying restriction.
                    checkbox.isChecked = entry.blocked
                    showBlockDialog(entry.address)
                }
                control = checkbox
            }
            control.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && !restoringFocus) {
                    focusedAddress = entry.address
                    focusAdd = false
                }
            }
            rows.addView(row)
            control
        }
        if (entries.isEmpty()) {
            rows.addView(TextView(requireContext()).apply { setText(R.string.blocked_domains_empty) })
        }
        controls.forEachIndexed { index, control ->
            control.setOnKeyListener { _, key, event ->
                val destination = when (key) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> control
                    KeyEvent.KEYCODE_DPAD_UP -> controls.getOrNull(index - 1) ?: add
                    KeyEvent.KEYCODE_DPAD_DOWN -> controls.getOrNull(index + 1) ?: control
                    else -> return@setOnKeyListener false
                }
                if (event.action == KeyEvent.ACTION_DOWN) destination.requestFocus()
                true
            }
        }
        add.setOnKeyListener { _, key, event ->
            if (key !in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) return@setOnKeyListener false
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                controls.firstOrNull()?.requestFocus()
            }
            true
        }
        val index = entries.indexOfFirst { it.address == focusedAddress }.takeIf { it >= 0 } ?: 0
        val target = if (focusAdd || controls.isEmpty()) add else controls[index]
        root.post {
            if (view === root) {
                target.requestFocus()
                // Touch mode may refuse checkbox focus, so explicitly reveal a newly added row.
                if (scrollToTop) root.requireViewById<View>(R.id.website_scroll).scrollTo(0, 0)
            }
            restoringFocus = false
        }
    }

    private fun change(operation: () -> Unit) {
        try {
            operation()
        } catch (_: Exception) {
            Toast.makeText(requireContext(), R.string.blocked_domains_save_failed, Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun showBlockDialog(address: String) {
        val entry = try {
            controller.entries().firstOrNull { it.address == address }
        } catch (_: Exception) {
            Toast.makeText(requireContext(), R.string.blocked_domains_read_failed, Toast.LENGTH_LONG).show()
            refresh()
            return
        }
        if (entry == null || entry.permanent) {
            refresh()
            return
        }
        blockDialog?.dismiss()
        blockDialog = AlertDialog.Builder(requireContext())
            .setItems(arrayOf(
                getString(if (entry.blocked) R.string.unblock_app_button else R.string.block_temporarily_action),
                getString(R.string.block_permanently_action),
            )) { _, position ->
                if (position == 0) change { controller.setBlocked(address, !entry.blocked) }
                else showPermanentDialog(address)
            }
            .create().also { dialog ->
                dialog.setOnDismissListener { blockDialog = null }
                dialog.show()
            }
    }

    private fun showPermanentDialog(address: String) {
        permanentDialog?.dismiss()
        permanentDialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.blocked_domains_permanent_action)
            .setMessage(getString(R.string.blocked_domains_permanent_confirmation, address))
            .setNegativeButton(R.string.cancel_changes_button, null)
            .setPositiveButton(R.string.blocked_domains_permanent_action) { _, _ ->
                change { controller.permanentlyBlock(address) }
            }
            .create().also { dialog ->
                dialog.setOnDismissListener { permanentDialog = null }
                dialog.show()
            }
    }

    private fun showAddDialog() {
        val context = requireContext()
        val input = object : EditText(context) {
            override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
                // The device's T9 keyboard consumes Down; explicitly leave this single-line field.
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        clearComposingText()
                        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                            .hideSoftInputFromWindow(windowToken, 0)
                        addDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
                    }
                    return true
                }
                return super.onKeyPreIme(keyCode, event)
            }
        }.apply {
            id = android.R.id.edit
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            hint = getString(R.string.blocked_domains_address_hint)
            contentDescription = getString(R.string.blocked_domains_add)
        }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(context).apply {
            setPadding(padding, 0, padding, 0)
            addView(input)
        }
        addDialog = AlertDialog.Builder(context)
            .setTitle(R.string.blocked_domains_add)
            .setMessage(R.string.blocked_domains_address_help)
            .setView(container)
            .setNegativeButton(R.string.cancel_changes_button, null)
            .setPositiveButton(R.string.blocked_domains_add_and_block, null)
            .create().also { dialog ->
                dialog.setOnDismissListener { addDialog = null }
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        try {
                            val address = controller.add(input.text.toString())
                            focusedAddress = address
                            focusAdd = false
                            dialog.dismiss()
                            refresh(scrollToTop = true)
                        } catch (e: WebsiteInputException) {
                            input.error = getString(when (e.reason) {
                                WebsiteInputError.INVALID -> R.string.blocked_domains_address_help
                                WebsiteInputError.DUPLICATE -> R.string.blocked_domains_duplicate
                                WebsiteInputError.LIMIT -> R.string.blocked_domains_limit
                            })
                        } catch (_: Exception) {
                            input.error = getString(R.string.blocked_domains_save_failed)
                            refresh()
                        }
                    }
                }
                dialog.show()
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("address", focusedAddress)
        outState.putBoolean("add", focusAdd)
    }

    override fun onDestroyView() {
        addDialog?.dismiss()
        addDialog = null
        blockDialog?.dismiss()
        blockDialog = null
        permanentDialog?.dismiss()
        permanentDialog = null
        super.onDestroyView()
    }
}
