package eu.dumbdroid.deviceowner.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.InternetPolicyController
import eu.dumbdroid.deviceowner.policy.InternetPolicyResult

class InternetControlsFragment : Fragment(R.layout.fragment_internet_controls) {
    private var dnsDialog: AlertDialog? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // ScrollView makes itself focusable in its constructor, overriding XML.
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.defaultFocusHighlightEnabled = false
        view.requireViewById<View>(R.id.edit_domains_button).setOnClickListener {
            parentFragmentManager.beginTransaction()
                .replace(R.id.content_container, BlockedWebsitesFragment())
                .addToBackStack(null)
                .commit()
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
        view.requireViewById<Switch>(R.id.block_tethering_switch).setOnClickListener { control ->
            val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
            reportInternetResult(manager.setTetheringBlocked((control as Switch).isChecked))
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // This is the first control, and the return destination from its subpage.
        val menu = requireView()
        menu.post {
            if (view === menu) menu.requireViewById<View>(R.id.edit_domains_button).requestFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshInternetControls()
    }

    private fun refreshInternetControls() {
        val view = view ?: return
        val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
        val dns = manager.dnsState()
        view.requireViewById<Switch>(R.id.filtering_dns_switch).apply {
            isChecked = dns?.hostname != null
            isEnabled = dns != null
            // Do not describe a user-selected provider as AdGuard.
            setText(if (dns?.hostname != null && dns.hostname != InternetPolicyController.DEFAULT_HOSTNAME)
                R.string.filtering_dns_custom else R.string.filtering_dns_label)
        }
        val error = when {
            !manager.isSupportedUser -> R.string.internet_control_primary_user
            dns == null -> R.string.internet_control_unknown
            dns.hostname != null && !dns.applied -> R.string.filtering_dns_incomplete
            dns.hostname == null && dns.locked -> R.string.filtering_dns_elsewhere
            else -> null
        }
        view.requireViewById<TextView>(R.id.filtering_dns_status).apply {
            visibility = if (error == null) View.GONE else View.VISIBLE
            text = error?.let { getString(it) }
        }
        val tethering = manager.isTetheringBlocked()
        view.requireViewById<Switch>(R.id.block_tethering_switch).apply {
            isChecked = tethering == true
            isEnabled = tethering != null
        }
    }

    private fun showDnsDialog() {
        val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
        dnsDialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.filtering_dns_label)
            .setMessage(R.string.filtering_dns_family_description)
            .setNegativeButton(R.string.cancel_changes_button, null)
            .setNeutralButton(R.string.filtering_dns_custom) { _, _ -> showCustomDnsDialog() }
            .setPositiveButton(R.string.filtering_dns_save) { _, _ ->
                reportInternetResult(manager.setDns(InternetPolicyController.DEFAULT_HOSTNAME))
            }
            .show().also { dialog ->
                val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                // The system button bar is wrapped in a ScrollView on this device.
                // Keep its buttons navigable without focusing the whole container.
                var parent = save.parent as? View
                while (parent != null) {
                    if (parent is ScrollView) {
                        parent.isFocusable = false
                        parent.isFocusableInTouchMode = false
                        parent.defaultFocusHighlightEnabled = false
                    }
                    parent = parent.parent as? View
                }
                save.requestFocus()
            }
    }

    private fun showCustomDnsDialog() {
        val manager = (requireActivity() as MainActivity).getInternetRestrictionManager()
        val input = EditText(requireContext()).apply {
            id = android.R.id.edit
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            hint = getString(R.string.filtering_dns_hostname_hint)
            contentDescription = hint
            setText(manager.dnsState()?.hostname.orEmpty())
            selectAll()
        }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(requireContext()).apply {
            setPadding(padding, 0, padding, 0)
            addView(input)
        }
        dnsDialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.filtering_dns_custom)
            .setMessage(R.string.filtering_dns_custom_description)
            .setView(container)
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

    private fun reportInternetResult(result: InternetPolicyResult) {
        val message = when (result) {
            InternetPolicyResult.APPLIED -> null
            InternetPolicyResult.INVALID_HOSTNAME -> R.string.filtering_dns_invalid
            InternetPolicyResult.RESTRICTED_ELSEWHERE -> R.string.internet_control_external
            InternetPolicyResult.FAILED -> R.string.internet_control_failed
        }
        if (message != null) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        refreshInternetControls()
    }

    override fun onDestroyView() {
        dnsDialog?.dismiss()
        dnsDialog = null
        super.onDestroyView()
    }
}
