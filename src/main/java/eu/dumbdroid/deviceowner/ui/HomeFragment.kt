package eu.dumbdroid.deviceowner.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.fragment.app.Fragment
import eu.dumbdroid.deviceowner.R

class HomeFragment : Fragment(R.layout.fragment_home) {
    enum class Page(val buttonId: Int) {
        TEMPORARY(R.id.temporary_blocks_row),
        PERMANENT(R.id.permanent_blocks_row),
        INTERNET(R.id.internet_controls_row),
        INSTALLATION(R.id.app_installation_row),
        PIN(R.id.pin_setup_row),
    }

    private var selectedPage = Page.TEMPORARY
    private var restoringFocus = true
    private var previousStatusBarColor = 0
    private var previousLightStatusBar = false

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        val window = requireActivity().window
        previousStatusBarColor = window.statusBarColor
        previousLightStatusBar = window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
        val attributes = requireView().context.obtainStyledAttributes(
            intArrayOf(android.R.attr.colorBackground, android.R.attr.windowLightStatusBar),
        )
        try {
            window.statusBarColor = attributes.getColor(0, previousStatusBarColor)
            setLightStatusBar(attributes.getBoolean(1, false))
        } finally {
            attributes.recycle()
        }
    }

    @Suppress("DEPRECATION")
    override fun onPause() {
        requireActivity().window.statusBarColor = previousStatusBarColor
        setLightStatusBar(previousLightStatusBar)
        super.onPause()
    }

    @Suppress("DEPRECATION")
    private fun setLightStatusBar(light: Boolean) {
        val decor = requireActivity().window.decorView
        decor.systemUiVisibility = if (light) {
            decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        } else {
            decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedPage = Page.values().firstOrNull {
            it.name == savedInstanceState?.getString(STATE_SELECTED_PAGE)
        } ?: Page.TEMPORARY
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        restoringFocus = true
        // ScrollView makes itself focusable in its constructor, overriding XML.
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.defaultFocusHighlightEnabled = false
        for (page in Page.values()) {
            val button = view.requireViewById<View>(page.buttonId)
            button.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && !restoringFocus) {
                    selectedPage = page
                }
            }
            button.setOnClickListener {
                selectedPage = page
                restoringFocus = true
                (requireActivity() as Callback).onOpenPage(page)
            }
            button.setOnKeyListener { _, keyCode, event ->
                val nextIndex = when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> page.ordinal - 1
                    KeyEvent.KEYCODE_DPAD_DOWN -> page.ordinal + 1
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> page.ordinal
                    else -> return@setOnKeyListener false
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    Page.values().getOrNull(nextIndex)?.let {
                        view.requireViewById<View>(it.buttonId).requestFocus()
                    }
                }
                // Keep focus on the list without wrapping at either end.
                true
            }
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        val menu = requireView()
        // Wait until the restored hierarchy is attached: its default focus pass can
        // otherwise replace our selection with the first row when returning with Back.
        menu.post {
            if (view !== menu) return@post
            menu.requireViewById<View>(selectedPage.buttonId).requestFocus()
            restoringFocus = false
        }
    }

    override fun onDestroyView() {
        restoringFocus = true
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SELECTED_PAGE, selectedPage.name)
        super.onSaveInstanceState(outState)
    }

    interface Callback {
        fun onOpenPage(page: Page)
    }

    companion object {
        private const val STATE_SELECTED_PAGE = "selected_page"
    }
}
