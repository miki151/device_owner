package eu.dumbdroid.deviceowner.ui

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import eu.dumbdroid.deviceowner.R
import eu.dumbdroid.deviceowner.policy.DeviceRestrictionManager
import eu.dumbdroid.deviceowner.policy.InternetRestrictionManager
import eu.dumbdroid.deviceowner.storage.PinStorage

class MainActivity : FragmentActivity(),
    PinEntryFragment.Callback,
    HomeFragment.Callback,
    ChangePinFragment.Callback {

    private lateinit var pinStorage: PinStorage
    private lateinit var restrictionManager: DeviceRestrictionManager
    private lateinit var internetRestrictionManager: InternetRestrictionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        pinStorage = PinStorage(this)
        restrictionManager = DeviceRestrictionManager(this)
        internetRestrictionManager = InternetRestrictionManager(this)

        // Restore the current screen unless the global PIN gate must be shown.
        if (savedInstanceState == null || pinStorage.isPinSet()) {
            showNextScreen()
        }
    }

    override fun onPause() {
        if (pinStorage.isPinSet()) {
            showPinEntry()
        }
        super.onPause()
    }

    private fun showPinEntry() {
        if (!pinStorage.isPinSet()) {
            showHomeScreen()
            return
        }
        // No protected subpage may remain accessible through Back.
        supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(R.id.content_container, PinEntryFragment.newInstance())
            .commitNow()
    }

    private fun showHomeScreen() {
        supportFragmentManager.beginTransaction()
            .replace(R.id.content_container, HomeFragment())
            .commit()
    }

    override fun onPinVerified() {
        showHomeScreen()
    }

    override fun onOpenPage(page: HomeFragment.Page) {
        val fragment = when (page) {
            HomeFragment.Page.APP_BLOCKS -> RestrictionFragment()
            HomeFragment.Page.INTERNET -> InternetControlsFragment()
            HomeFragment.Page.INSTALLATION -> AppInstallationFragment()
            HomeFragment.Page.PIN -> ChangePinFragment.newInstance()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.content_container, fragment)
            .addToBackStack(null)
            .commit()
    }

    override fun onPinUpdated() {
        supportFragmentManager.popBackStack()
    }

    fun getPinStorage(): PinStorage = pinStorage
    fun getRestrictionManager(): DeviceRestrictionManager = restrictionManager
    fun getInternetRestrictionManager(): InternetRestrictionManager = internetRestrictionManager

    private fun showNextScreen() {
        if (pinStorage.isPinSet()) {
            showPinEntry()
        } else {
            showHomeScreen()
        }
    }
}
