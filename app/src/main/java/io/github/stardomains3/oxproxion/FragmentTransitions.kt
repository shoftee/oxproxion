package io.github.stardomains3.oxproxion

import android.content.Context
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.transition.MaterialSharedAxis

/**
 * Material 3 forward/backward motion for every screen pushed onto this fragment manager.
 *
 * Opening a screen slides it in from the end while the previous one slides out to the
 * start (shared X axis); Back reverses it. The transitions are assigned as each fragment
 * attaches, so the individual `beginTransaction()` call sites need no changes.
 */
fun FragmentManager.installSharedAxisTransitions() {
    registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentPreAttached(fm: FragmentManager, f: Fragment, context: Context) {
            if (f is DialogFragment) return
            // Leaving for a deeper screen, and coming back from it.
            f.exitTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
            f.reenterTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
            // The chat list is the root, and the chat reopened at launch is simply there:
            // neither arrives from another screen.
            val appearsWithApp = f is SavedChatsFragment ||
                f.arguments?.getBoolean(ChatNavigation.ARG_COLD_START) == true
            if (!appearsWithApp) {
                f.enterTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
                f.returnTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
            }
        }
    }, false)
}
