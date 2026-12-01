package eu.dumbdroid.deviceowner.ui

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.Switch
import android.widget.Toast
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.DeviceRestrictionManager
import eu.dumbdroid.deviceowner.policy.PolicyChangeResult

class AppInstallationFragment : Fragment(R.layout.fragment_app_installation) {
    private var confirmationDialog: AlertDialog? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // ScrollView otherwise takes focus even when disabled in XML.
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.defaultFocusHighlightEnabled = false
        view.requireViewById<Switch>(R.id.app_installation_switch).setOnClickListener { control ->
            val blocked = (control as Switch).isChecked
            // The switch reflects the applied policy while confirmation is pending.
            refreshState()
            if (blocked) {
                confirmationDialog?.dismiss()
                confirmationDialog = AlertDialog.Builder(requireContext())
                    .setMessage(R.string.app_installation_block_confirmation)
                    .setNegativeButton(R.string.cancel_changes_button, null)
                    .setPositiveButton(R.string.continue_button) { _, _ -> setBlocked(true) }
                    .create().also { dialog ->
                        dialog.setOnDismissListener { confirmationDialog = null }
                        dialog.show()
                    }
            } else {
                setBlocked(false)
            }
        }
    }

    private fun setBlocked(blocked: Boolean) {
        val manager = (requireActivity() as MainActivity).getRestrictionManager()
        val result = manager.setPlayStoreRestricted(blocked)
        if (result.applied) {
            val message = if (result == PolicyChangeResult.BLOCKED_BY_OTHER) {
                getString(R.string.app_unblocked_but_restricted)
            } else {
                getString(
                    if (blocked) R.string.app_temporarily_blocked else R.string.app_unblocked,
                    getString(R.string.play_store_block_label),
                )
            }
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        } else {
            result.showFailure(requireContext())
        }
        // Read back policy state even after a failed or partially applied operation.
        refreshState()
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    private fun refreshState() {
        val view = requireView()
        val manager = (requireActivity() as MainActivity).getRestrictionManager()
        val canManagePolicies = manager.canManagePolicies()
        val playStore = manager.getInstalledApplication(DeviceRestrictionManager.PLAY_STORE_PACKAGE)
        val state = manager.getBlockState(DeviceRestrictionManager.PLAY_STORE_PACKAGE)
        view.requireViewById<Switch>(R.id.app_installation_switch).apply {
            isChecked = state.requested
            isEnabled = canManagePolicies && playStore != null && state.snapshot != null
        }
    }

    override fun onDestroyView() {
        confirmationDialog?.dismiss()
        confirmationDialog = null
        super.onDestroyView()
    }
}
