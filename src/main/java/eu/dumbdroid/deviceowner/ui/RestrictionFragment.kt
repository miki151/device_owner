package eu.dumbdroid.deviceowner.ui

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.DeviceRestrictionManager
import eu.dumbdroid.deviceowner.policy.PolicyChangeResult
import java.util.Locale

class RestrictionFragment : Fragment() {

    private var appGrid: GridView? = null
    private var gridAdapter: AppGridAdapter? = null
    private var appListEmptyText: TextView? = null
    private var policyAccessWarning: TextView? = null
    private var appDialog: AlertDialog? = null
    private var selectedPackage: String? = null
    private val permanentMode: Boolean
        get() = arguments?.getBoolean(ARG_PERMANENT) ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedPackage = savedInstanceState?.getString(STATE_SELECTED_PACKAGE)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.fragment_restriction, container, false)
        appGrid = view.findViewById(R.id.app_grid)
        appListEmptyText = view.findViewById(R.id.app_list_empty_text)
        policyAccessWarning = view.findViewById(R.id.device_owner_warning)
        view.requireViewById<TextView>(R.id.app_list_header).setText(
            if (permanentMode) R.string.permanent_app_blocks_title else R.string.temporary_app_blocks_title,
        )
        view.requireViewById<TextView>(R.id.permanent_block_description).isVisible = permanentMode
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        gridAdapter = AppGridAdapter()
        appGrid?.apply {
            adapter = gridAdapter
            emptyView = appListEmptyText
            setOnItemClickListener { _, _, position, _ ->
                val row = gridAdapter?.getItem(position) ?: return@setOnItemClickListener
                selectedPackage = row.app.packageName
                showAppPrompt(row.app)
            }
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, item: View?, position: Int, id: Long) {
                    selectedPackage = gridAdapter?.getItem(position)?.app?.packageName
                }

                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    private fun refreshState() {
        val activity = requireActivity() as MainActivity
        val restrictionManager = activity.getRestrictionManager()
        val canManagePolicies = restrictionManager.canManagePolicies()
        val permanentlyBlockedPackages = restrictionManager.getPermanentlyBlockedApplications()
        val apps = restrictionManager.getManageableApplications()

        val rows = apps
            .distinctBy { it.packageName }
            .map { app ->
                val isPermanent = permanentlyBlockedPackages.contains(app.packageName)
                val state = restrictionManager.getBlockState(app.packageName)
                AppRow(
                    app = app,
                    isBlocked = isPermanent || state.requested,
                    state = state,
                    isPermanent = isPermanent,
                )
            }
            .sortedBy { it.app.label.lowercase(Locale.getDefault()) }

        policyAccessWarning?.isVisible = !canManagePolicies
        val selection = rows.indexOfFirst { it.app.packageName == selectedPackage }.coerceAtLeast(0)
        gridAdapter?.apply {
            items = rows
            notifyDataSetChanged()
        }
        if (rows.isNotEmpty()) {
            appGrid?.setSelection(selection)
            appGrid?.requestFocus()
        }
    }

    private inner class AppGridAdapter : BaseAdapter() {
        var items: List<AppRow> = emptyList()

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): AppRow = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val itemView = convertView ?: LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_restriction, parent, false)
            val row = getItem(position)
            val restrictionManager = (requireActivity() as MainActivity).getRestrictionManager()
            val iconView = itemView.requireViewById<ImageView>(R.id.app_icon)
            val nameView = itemView.requireViewById<TextView>(R.id.app_name)
            val badge = itemView.requireViewById<ImageView>(R.id.app_block_badge)
            val iconFrame = itemView.requireViewById<View>(R.id.app_icon_frame)
            // Match Trebuchet's 60dp drawer icons, shrinking only on narrower displays.
            val density = resources.displayMetrics.density
            val iconSize = minOf((60 * density).toInt(),
                ((parent as GridView).columnWidth - (8 * density).toInt()).coerceAtLeast(1))
            iconFrame.layoutParams = iconFrame.layoutParams.apply {
                width = iconSize
                height = iconSize
            }
            iconView.setImageDrawable(restrictionManager.getApplicationIcon(row.app.packageName))
            nameView.text = row.app.label
            val visiblyBlocked = row.isBlocked || row.state.snapshot?.actualHidden == true
            val labelColors = nameView.context.obtainStyledAttributes(intArrayOf(
                if (visiblyBlocked) android.R.attr.textColorSecondary else android.R.attr.textColorPrimary,
            ))
            try {
                // Reset on every bind so recycled or newly unblocked tiles regain their normal color.
                nameView.setTextColor(labelColors.getColor(0, if (visiblyBlocked) Color.GRAY else Color.BLACK))
            } finally {
                labelColors.recycle()
            }
            nameView.alpha = if (visiblyBlocked) 0.5f else 1.0f
            badge.isVisible = visiblyBlocked
            badge.setImageResource(
                if (row.isPermanent) R.drawable.ic_permanent_block else R.drawable.ic_lock_closed,
            )
            badge.setColorFilter(
                if (row.isPermanent) resources.getColor(R.color.permanent_block_icon, null)
                else Color.BLACK,
            )
            val description = when {
                row.isPermanent -> getString(R.string.app_is_permanently_blocked_description, row.app.label)
                visiblyBlocked -> getString(R.string.app_temporarily_blocked, row.app.label)
                else -> row.app.label
            }
            itemView.contentDescription = listOfNotNull(
                description, row.state.statusText(requireContext()),
            ).joinToString(". ")
            return itemView
        }
    }

    private fun showAppPrompt(app: DeviceRestrictionManager.ManagedApp) {
        val manager = (requireActivity() as MainActivity).getRestrictionManager()
        // Re-read on activation so a stale tile cannot offer an invalid action.
        val state = manager.getBlockState(app.packageName)
        val permanent = manager.isApplicationPermanentlyBlocked(app.packageName)
        val canManage = manager.canManagePolicies()
        val canEdit = canManage && state.snapshot != null && !permanent
        val message = when {
            permanent -> getString(R.string.permanent_app_block_info)
            !canManage -> getString(R.string.status_policy_access_missing)
            state.snapshot == null -> getString(R.string.app_policy_state_unknown)
            permanentMode -> getString(R.string.confirm_permanent_block_message, app.label)
            state.requested -> getString(R.string.confirm_temporary_unblock_message, app.label)
            else -> getString(R.string.confirm_temporary_block_message, app.label)
        }
        val details = listOfNotNull(message, state.statusText(requireContext())).distinct().joinToString("\n\n")
        appDialog?.dismiss()
        appDialog = AlertDialog.Builder(requireContext())
            .setTitle(app.label)
            .setMessage(details)
            .apply {
                if (canEdit) {
                    setPositiveButton(when {
                        permanentMode -> R.string.confirm_permanent_block_positive
                        state.requested -> R.string.unblock_app_button
                        else -> R.string.block_app_button
                    }) { _, _ ->
                        if (permanentMode) permanentlyBlock(app)
                        else setTemporaryBlock(app, !state.requested)
                    }
                    setNegativeButton(R.string.confirm_changes_negative, null)
                } else {
                    setPositiveButton(android.R.string.ok, null)
                }
            }
            .show()
    }

    private fun setTemporaryBlock(
        app: DeviceRestrictionManager.ManagedApp,
        blocked: Boolean,
    ) {
        val activity = requireActivity() as MainActivity
        val restrictionManager = activity.getRestrictionManager()
        val result = restrictionManager.setApplicationBlocked(app.packageName, blocked)

        if (result.applied) {
            val message = if (result == PolicyChangeResult.BLOCKED_BY_OTHER) {
                getString(R.string.app_unblocked_but_restricted)
            } else {
                getString(
                    if (blocked) R.string.app_temporarily_blocked else R.string.app_unblocked,
                    app.label,
                )
            }
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        } else {
            result.showFailure(requireContext())
        }
        // Recovery may have recorded a policy even when the requested operation failed.
        refreshState()
    }

    private fun permanentlyBlock(app: DeviceRestrictionManager.ManagedApp) {
        val restrictionManager = (requireActivity() as MainActivity).getRestrictionManager()
        val result = restrictionManager.setApplicationPermanentlyBlocked(app.packageName)
        if (result.applied) {
            Toast.makeText(
                requireContext(),
                getString(R.string.app_permanently_blocked, app.label),
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            result.showFailure(requireContext())
        }
        refreshState()
    }

    override fun onDestroyView() {
        appDialog?.dismiss()
        appDialog = null
        appGrid?.adapter = null
        appGrid = null
        gridAdapter = null
        appListEmptyText = null
        policyAccessWarning = null
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SELECTED_PACKAGE, selectedPackage)
        super.onSaveInstanceState(outState)
    }

    private data class AppRow(
        val app: DeviceRestrictionManager.ManagedApp,
        val isBlocked: Boolean,
        val state: DeviceRestrictionManager.BlockState,
        val isPermanent: Boolean,
    )

    companion object {
        private const val ARG_PERMANENT = "permanent"
        private const val STATE_SELECTED_PACKAGE = "selected_package"

        fun newInstance(permanent: Boolean): RestrictionFragment = RestrictionFragment().apply {
            arguments = Bundle().apply { putBoolean(ARG_PERMANENT, permanent) }
        }
    }
}
