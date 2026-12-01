package io.github.a092devs.nexfusion.extras.adobescan.fingerprints

import io.github.a092devs.nexfusion.morphe.Fingerprint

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
