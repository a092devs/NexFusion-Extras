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
