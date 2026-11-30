package eu.dumbdroid.deviceowner.ui

import android.app.Dialog
import android.os.Bundle
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.DomainBlocklist
import eu.dumbdroid.deviceowner.policy.InternetPolicyController
import eu.dumbdroid.deviceowner.policy.InternetPolicyResult

class InternetControlsFragment : Fragment() {
    private var dnsDialog: AlertDialog? = null
    private var domainDialog: Dialog? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_internet_controls, container, false).apply {
        isFocusable = false
        isFocusableInTouchMode = false
        defaultFocusHighlightEnabled = false
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.requireViewById<Button>(R.id.edit_domains_button).setOnClickListener {
            showDomainBlocklist()
        }
        view.requireViewById<Switch>(R.id.filtering_dns_switch).setOnClickListener { control ->
            val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
            if ((control as Switch).isChecked) {
                refreshInternetControls()
                showDnsDialog()
            } else {
                reportInternetResult(manager.setDns(null))
            }
        }
        view.requireViewById<Button>(R.id.edit_dns_button).setOnClickListener { showDnsDialog() }
        view.requireViewById<Switch>(R.id.block_tethering_switch).setOnClickListener { control ->
            val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
            reportInternetResult(manager.setTetheringBlocked((control as Switch).isChecked))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshInternetControls()
    }

    private fun refreshInternetControls() {
        val view = view ?: return
        val activity = requireActivity() as MainActivity
        val manager = activity.getInternetRestrictionManager()
        val dns = manager.dnsState()
        val tethering = manager.isTetheringBlocked()

        val dnsSwitch = view.requireViewById<Switch>(R.id.filtering_dns_switch)
        dnsSwitch.isChecked = dns?.hostname != null
        dnsSwitch.isEnabled = dns != null
        view.requireViewById<TextView>(R.id.filtering_dns_status).text = when {
            !manager.isSupportedUser -> getString(R.string.internet_control_primary_user)
            dns == null -> getString(R.string.internet_control_unknown)
            dns.applied -> getString(R.string.filtering_dns_on, dns.hostname)
            dns.hostname != null -> getString(R.string.filtering_dns_incomplete)
            dns.locked -> getString(R.string.filtering_dns_elsewhere)
            else -> getString(R.string.filtering_dns_off)
        }
        view.requireViewById<Button>(R.id.edit_dns_button).isVisible = dns?.hostname != null

        val tetheringSwitch = view.requireViewById<Switch>(R.id.block_tethering_switch)
        tetheringSwitch.isChecked = tethering == true
        tetheringSwitch.isEnabled = tethering != null
        view.requireViewById<TextView>(R.id.block_tethering_status).setText(when {
            !manager.isSupportedUser -> R.string.internet_control_primary_user
            tethering == null -> R.string.internet_control_unknown
            tethering -> R.string.block_tethering_on
            else -> R.string.block_tethering_off
        })
    }

    private fun showDnsDialog() {
        val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            hint = getString(R.string.filtering_dns_hostname_hint)
            contentDescription = hint
            setText(manager.dnsState()?.hostname ?: InternetPolicyController.DEFAULT_HOSTNAME)
            selectAll()
        }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val inputContainer = android.widget.FrameLayout(requireContext()).apply {
            setPadding(padding, 0, padding, 0)
            addView(input)
        }
        dnsDialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.filtering_dns_dialog_title)
            .setMessage(R.string.filtering_dns_dialog_message)
            .setView(inputContainer)
            .setPositiveButton(R.string.filtering_dns_save, null)
            .setNegativeButton(R.string.cancel_changes_button, null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val result = manager.setDns(input.text.toString())
                        if (result == InternetPolicyResult.INVALID_HOSTNAME) {
                            input.error = getString(R.string.filtering_dns_invalid)
                        } else {
                            dialog.dismiss()
                            reportInternetResult(result)
                        }
                    }
                }
                dialog.show()
            }
    }

    private fun showDomainBlocklist() {
        val blocklist = DomainBlocklist()
        if (!blocklist.available) {
            domainDialog = AlertDialog.Builder(requireContext()).setTitle(R.string.blocked_domains_title)
                .setMessage(R.string.blocked_domains_update_required)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val context = requireContext()
        val padding = (16 * resources.displayMetrics.density).toInt()
        var focusSave: (() -> Unit)? = null
        val input = object : EditText(context) {
            override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
                val textLayout = layout
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && selectionStart == selectionEnd &&
                    selectionEnd >= 0 && textLayout != null &&
                    (text.isNullOrEmpty() ||
                        textLayout.getLineForOffset(selectionEnd) == textLayout.lineCount - 1)) {
                    // T9 consumes Down and uses Back for deletion. Leave the last line directly.
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        focusSave?.invoke()
                    }
                    return true
                }
                return super.onKeyPreIme(keyCode, event)
            }
        }.apply {
            id = android.R.id.edit
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            gravity = Gravity.TOP or Gravity.START
            setHorizontallyScrolling(false)
            hint = "reddit.com\nexample.com"
            nextFocusDownId = android.R.id.button1
        }
        try {
            input.setText(blocklist.read())
            input.setSelection(input.text.length)
        } catch (e: Exception) {
            Toast.makeText(context, R.string.blocked_domains_read_failed, Toast.LENGTH_LONG).show()
            return
        }
        // Keep the editor and actions inside the available screen, even with the IME open.
        val dialog = Dialog(context, R.style.Theme_DeviceOwner)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(TextView(context).apply {
                setText(R.string.blocked_domains_title)
                setTextAppearance(androidx.appcompat.R.style.TextAppearance_AppCompat_Title)
            })
            addView(TextView(context).apply {
                setText(R.string.blocked_domains_editor_help)
                setPadding(0, padding / 2, 0, padding / 2)
            })
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val cancel = Button(context).apply {
            id = android.R.id.button2
            setText(R.string.cancel_changes_button)
            nextFocusUpId = input.id
            nextFocusRightId = android.R.id.button1
            setOnClickListener { dialog.dismiss() }
        }
        val save = Button(context).apply {
            id = android.R.id.button1
            isFocusableInTouchMode = true
            setText(R.string.blocked_domains_save)
            nextFocusUpId = input.id
            nextFocusLeftId = cancel.id
            setOnClickListener {
                try {
                    blocklist.save(input.text.toString())
                    dialog.dismiss()
                } catch (e: IllegalArgumentException) {
                    input.error = e.message
                    input.requestFocus()
                } catch (e: Exception) {
                    input.error = getString(R.string.blocked_domains_save_failed)
                    input.requestFocus()
                }
            }
        }
        focusSave = {
            input.clearComposingText()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(input.windowToken, 0)
            save.requestFocus()
        }
        for (button in listOf(cancel, save)) {
            actions.addView(button, LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        content.addView(actions)
        dialog.setContentView(content)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnDismissListener { domainDialog = null }
        domainDialog = dialog
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        input.requestFocus()
        input.post {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun reportInternetResult(result: InternetPolicyResult) {
        Toast.makeText(requireContext(), when (result) {
            InternetPolicyResult.APPLIED -> R.string.internet_control_updated
            InternetPolicyResult.INVALID_HOSTNAME -> R.string.filtering_dns_invalid
            InternetPolicyResult.RESTRICTED_ELSEWHERE -> R.string.internet_control_external
            InternetPolicyResult.FAILED -> R.string.internet_control_failed
        }, Toast.LENGTH_LONG).show()
        refreshInternetControls()
    }

    override fun onDestroyView() {
        domainDialog?.dismiss()
        domainDialog = null
        dnsDialog?.dismiss()
        dnsDialog = null
        super.onDestroyView()
    }
}
