package com.manichord.mgit.auth

import androidx.appcompat.app.AlertDialog
import me.sheimi.android.activities.SheimiFragmentActivity
import me.sheimi.sgit.MGitApplication
import me.sheimi.sgit.R
import timber.log.Timber

/**
 * After a github.com HTTPS auth failure, offers the existing OAuth Device Flow as an alternative to
 * fishing for a Personal Access Token (#148). The app already ships GitHub sign-in in Settings;
 * this just surfaces it at the point of failure, where people otherwise hit a dead end and go
 * looking for a PAT.
 *
 * Kept in Kotlin so the device-flow callback (a Kotlin lambda over the sealed [DeviceFlowStatus])
 * is painless to consume; the legacy Java task layer calls in with plain [Runnable]s.
 */
object GitHubSignInPrompt {

    /**
     * @param errorInfo   title to show on the manual password/token prompt, or null for the default.
     * @param onConnected runs once a GitHub account is connected (the caller re-runs the failed op).
     * @param onManual    runs if the user opts to enter a token by hand (the existing prompt).
     */
    @JvmStatic
    fun offer(
        activity: SheimiFragmentActivity,
        errorInfo: String?,
        onConnected: Runnable,
        onManual: Runnable
    ) {
        val authManager = MGitApplication.getContext().githubAuthManager
        if (authManager == null || !authManager.isConfigured()) {
            // No OAuth app configured for this build; fall straight back to the token prompt.
            onManual.run()
            return
        }
        activity.runOnUiThread {
            AlertDialog.Builder(activity)
                .setTitle(R.string.github_signin_title)
                .setMessage(R.string.github_signin_message)
                .setPositiveButton(R.string.github_signin_connect) { d, _ ->
                    d.dismiss()
                    startFlow(activity, authManager, onConnected)
                }
                .setNegativeButton(R.string.github_signin_enter_token) { d, _ ->
                    d.dismiss()
                    onManual.run()
                }
                .show()
        }
    }

    private fun startFlow(
        activity: SheimiFragmentActivity,
        authManager: GitHubAuthManager,
        onConnected: Runnable
    ) {
        val progress = AlertDialog.Builder(activity)
            .setTitle(R.string.github_signin_title)
            .setMessage(R.string.github_signin_opening_browser)
            .setCancelable(false)
            .create()
        safely { progress.show() }

        // startDeviceFlow always invokes this on the main thread. It opens the browser itself.
        authManager.startDeviceFlow { status ->
            when (status) {
                is DeviceFlowStatus.WaitingForUser -> {
                    val msg = if (status.codePreFilled) {
                        activity.getString(R.string.github_signin_waiting)
                    } else {
                        activity.getString(R.string.github_signin_waiting_code, status.userCode)
                    }
                    safely { progress.setMessage(msg) }
                }
                is DeviceFlowStatus.Success -> {
                    safely { if (progress.isShowing) progress.dismiss() }
                    activity.showToastMessage(
                        activity.getString(R.string.github_signin_connected, status.account.username)
                    )
                    onConnected.run()
                }
                is DeviceFlowStatus.Failed -> {
                    safely { if (progress.isShowing) progress.dismiss() }
                    activity.showToastMessage(status.message)
                }
            }
        }
    }

    /** The host activity can be backgrounded while the browser is in front; a dialog op against a
     * gone window must not crash the sign-in. */
    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Timber.w(e, "GitHub sign-in dialog update skipped")
        }
    }
}
