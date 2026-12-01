package eu.dumbdroid.deviceowner.ui

import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import android.app.AlertDialog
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
    private val grayscale = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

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
            iconView.colorFilter = if (row.isPermanent) grayscale else null
            iconView.alpha = if (row.isPermanent) 0.5f else 1.0f
            nameView.text = row.app.label
            val visiblyBlocked = row.isBlocked || row.state.snapshot?.actualHidden == true
            val labelColors = nameView.context.obtainStyledAttributes(intArrayOf(
                if (row.isPermanent) android.R.attr.textColorSecondary else android.R.attr.textColorPrimary,
            ))
            try {
                // Reset on every bind so recycled or newly unblocked tiles regain their normal color.
                nameView.setTextColor(labelColors.getColor(0, if (row.isPermanent) Color.GRAY else Color.BLACK))
            } finally {
                labelColors.recycle()
            }
            nameView.alpha = if (row.isPermanent) 0.5f else 1.0f
            badge.isVisible = visiblyBlocked && !row.isPermanent
            badge.setImageResource(R.drawable.ic_lock_closed)
            badge.setColorFilter(Color.BLACK)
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
        appDialog?.dismiss()
        if (permanent || !canManage || state.snapshot == null) {
            val message = getString(when {
                permanent -> R.string.permanent_app_block_info
                !canManage -> R.string.status_policy_access_missing
                else -> R.string.app_policy_state_unknown
            })
            appDialog = AlertDialog.Builder(requireContext())
                .setTitle(app.label)
                .setMessage(listOfNotNull(message, state.statusText(requireContext()))
                    .distinct().joinToString("\n\n"))
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }

        // A titleless action chooser; reversible changes apply with this single selection.
        val actions = arrayOf(
            getString(if (state.requested) R.string.unblock_app_button else R.string.block_temporarily_action),
            getString(R.string.block_permanently_action),
        )
        appDialog = AlertDialog.Builder(requireContext())
            .setItems(actions) { _, position ->
                if (position == 0) setTemporaryBlock(app, !state.requested)
                else showPermanentBlockPrompt(app)
            }
            .show()
    }

    private fun showPermanentBlockPrompt(app: DeviceRestrictionManager.ManagedApp) {
        val manager = (requireActivity() as MainActivity).getRestrictionManager()
        val state = manager.getBlockState(app.packageName)
        if (!manager.canManagePolicies() || state.snapshot == null ||
            manager.isApplicationPermanentlyBlocked(app.packageName)) {
            showAppPrompt(app)
            return
        }
        val details = listOfNotNull(
            getString(R.string.confirm_permanent_block_message, app.label),
            state.statusText(requireContext()),
        ).distinct().joinToString("\n\n")
        appDialog?.dismiss()
        appDialog = AlertDialog.Builder(requireContext())
            .setTitle(app.label)
            .setMessage(details)
            .setPositiveButton(R.string.confirm_permanent_block_positive) { _, _ -> permanentlyBlock(app) }
            .setNegativeButton(R.string.confirm_changes_negative, null)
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
        private const val STATE_SELECTED_PACKAGE = "selected_package"
    }
}
