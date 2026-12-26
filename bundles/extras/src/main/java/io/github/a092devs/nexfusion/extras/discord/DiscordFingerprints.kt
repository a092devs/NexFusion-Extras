// Integrates Valenced/valenced (GPL-3.0).
// https://github.com/Valenced/valenced
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.discord

import io.github.a092devs.nexfusion.morphe.findMethodDirect

/**
 * Fallback fingerprint for `ReactInstance$loadJSBundle$1.loadScriptFromFile` when R8 renames it.
 */
val jsBundleLoaderDelegateMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass {
                interfaces { add("com.facebook.react.bridge.JSBundleLoaderDelegate") }
            }
            name = "loadScriptFromFile"
            addInvoke {
                declaredClass("com.facebook.react.runtime.ReactInstance")
            }
        }
    }.first()
}
