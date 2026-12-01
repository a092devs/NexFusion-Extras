package io.github.a092devs.nexfusion.extras.nokoprint.ui

import android.content.Context
import android.content.SharedPreferences
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.activityHome_a_method

val SkipWelcomeScreenPatch = patch(
    name = "Skip Welcome Screen",
    description = "Skips the first-launch popup by auto-accepting the privacy notice (the About menu still works).",
    use = false,
) {
    runCatching {
        activityHome_a_method.hookMethod {
            before { param ->
                val showDialog = param.args[0] as? Boolean ?: return@before
                if (!showDialog) {
                    PatcherLog.info { "NokoPrint: Skip Welcome Screen - auto-accepting privacy notice" }
                    // Auto-set the privacy_accepted preference
                    try {
                        val context = param.thisObject as? Context
                        context?.let { ctx ->
                            val prefs = ctx.getSharedPreferences("nokoprint_prefs", Context.MODE_PRIVATE)
                            prefs.edit().putBoolean("privacy_accepted", true).apply()
                            PatcherLog.info { "NokoPrint: Set privacy_accepted = true in SharedPreferences" }
                        }
                    } catch (e: Exception) {
                        PatcherLog.d("NokoPrint: Failed to set privacy_accepted preference")
                    }
                    // Call the post-consent method to continue app initialization
                    try {
                        val clazz = param.thisObject?.javaClass
                        val postConsentMethod = clazz?.getDeclaredMethod("onPrivacyAccepted")
                        postConsentMethod?.isAccessible = true
                        postConsentMethod?.invoke(param.thisObject)
                    } catch (e: Exception) {
                        PatcherLog.d("NokoPrint: Failed to invoke post-consent method")
                    }
                    param.result = null
                }
            }
        }

        PatcherLog.info { "NokoPrint: Skip Welcome Screen hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Skip Welcome Screen hook failed" }
    }
}