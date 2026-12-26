// Ported from ihatenodejs/aidans-patches (GPL-3.0).
// https://github.com/ihatenodejs/aidans-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.adobescan.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findClassDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import java.lang.reflect.Modifier

object adobeScan_tierEnumFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    strings = listOf("SCAN_PREMIUM")
)

object adobeScan_subscriptionEnumFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    strings = listOf(
        "SCAN_PREMIUM_SUBSCRIPTION",
        "ADOBE_SCAN_PLUS",
        "ACROBAT_PREMIUM_SUBSCRIPTION"
    )
)

object adobeScan_serviceEnumFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    strings = listOf(
        "COMPRESSPDF_SERVICE",
        "EDITPDF_SERVICE"
    )
)

val adobeScan_tierEnumClass = findClassDirect {
    adobeScan_tierEnumFingerprint().declaredClass!!
}

val adobeScan_tierGetterMethods = findMethodListDirect {
    val enumClassName = adobeScan_tierEnumFingerprint().className
    this.findMethod {
        matcher {
            returnType = enumClassName
            paramCount = 0
        }
    }.filter { !Modifier.isStatic(it.modifiers) && !it.isConstructor }
}

val adobeScan_subscriptionCheckMethods = findMethodListDirect {
    val subEnumClassName = adobeScan_subscriptionEnumFingerprint().className
    this.findMethod {
        matcher {
            paramTypes(subEnumClassName)
            returnType = "boolean"
        }
    }
}

val adobeScan_serviceCheckMethods = findMethodListDirect {
    val serviceEnumClassName = adobeScan_serviceEnumFingerprint().className
    this.findMethod {
        matcher {
            paramTypes(serviceEnumClassName)
            returnType = "boolean"
        }
    }
}

val adobeScan_timerNullSafeMethods = findMethodListDirect {
    this.findMethod {
        matcher {
            paramCount = 1
            returnType = "long"
        }
    }.filter { method ->
        Modifier.isStatic(method.modifiers) &&
            method.declaredClass?.sourceFile == "Timer.java" &&
            method.paramTypeNames.firstOrNull() == method.className
    }
}

object adobeScan_splashActivity_onCreateMethod : Fingerprint(
    definingClass = "Lcom/adobe/scan/android/SplashActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

object adobeScan_inMobi_isInitializedMethod : Fingerprint(
    definingClass = "Lcom/inmobi/sdk/InMobiSdk;",
    name = "isSDKInitialized",
    parameters = emptyList(),
    returnType = "Z",
)

object adobeScan_inMobi_initMethod : Fingerprint(
    definingClass = "Lcom/inmobi/sdk/InMobiSdk;",
    name = "init",
    returnType = "V",
)

object adobeScan_crashlytics_recordExceptionMethod : Fingerprint(
    definingClass = "Lcom/google/firebase/crashlytics/FirebaseCrashlytics;",
    name = "recordException",
    parameters = listOf("Ljava/lang/Throwable;"),
    returnType = "V",
)

object adobeScan_dgpMau_dispatchMauMethod : Fingerprint(
    definingClass = "Lcom/adobe/dgp/DGPMau;",
    name = "dispatchMau",
    parameters = emptyList(),
    returnType = "V",
)

object adobeScan_ajoHelper_readyForEventMethod : Fingerprint(
    definingClass = "Lcom/adobe/dcmanalytics/ajo/AJOHelper;",
    name = "readyForEvent",
    returnType = "Z",
)

object adobeScan_facebookInitProvider_onCreateMethod : Fingerprint(
    definingClass = "Lcom/facebook/internal/FacebookInitProvider;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "Z",
)

object adobeScan_authSignInActivity_onCreateMethod : Fingerprint(
    definingClass = "Lcom/adobe/creativesdk/foundation/internal/auth/AdobeAuthSignInActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

object adobeScan_imsLoginActivity_onCreateMethod : Fingerprint(
    definingClass = "Lcom/adobe/libs/services/auth/SVServiceIMSLoginActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)
