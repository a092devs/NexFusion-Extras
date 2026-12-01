package io.github.a092devs.nexfusion.extras.nokoprint.files

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.assetManager_openMethod

val RemoveExtraFilesPatch = patch(
    name = "Remove Extra Files",
    description = "Deletes hidden ad files and trackers to shrink the app.",
    use = false,
) {
    runCatching {
        assetManager_openMethod.hookMethod {
            before { param ->
                val path = param.args[0] as? String ?: return@before
                if (isAdRelatedAsset(path)) {
                    PatcherLog.info { "NokoPrint: Blocked access to ad asset: $path" }
                    throw java.io.FileNotFoundException("Asset blocked: $path")
                }
            }
        }
        PatcherLog.info { "NokoPrint: Remove Extra Files hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Remove Extra Files hook failed" }
    }
}

private fun isAdRelatedAsset(path: String): Boolean {
    val adAssetPatterns = listOf(
        "audience_network",
        "ad.html",
        "android_bridge.js",
        "aps-mraid.js",
        "aps_mobile_client_config.json",
        "dtb-m.js",
        "fyb_iframe_endcard_tmpl.html",
        "fyb_static_endcard_tmpl.html",
        "grs_sdk_global_route_config_opensdkService.json",
        "grs_sdk_server_config.json",
        "grs_sp.bks",
        "hmsincas.bks",
        "hmsrootcas.bks",
        "ia_js_load_monitor.txt",
        "ia_mraid_bridge.txt",
        "mraid.js",
        "mraid3.js",
        "omsdk-v1.js",
        "rv_binddatas.xml",
        "ui.js",
        "AppstoreAuthenticationKey.pem",
        "dic",
        "PubMatic_Logo.svg",
        "pob_info_button.svg",
        "pob_person_button.svg",
        "pob_mraid.js",
        "openwrapsdk.js",
        "com.moloco.sdk.xenoss.sdkdevkit.mraid.js",
        "mraid-bridge.js",
        "dsa_page.html",
        "mbridge_download_dialog_view.xml",
        "base_hms_app_root.cer",
        "grs_sdk_global_route_config_apptouchupdatesdk.json",
        "grs_sdk_global_route_config_updatesdk.json",
        "ad-viewer",
        "audience_network",
        "iads",
        "template",
        "applovin_consent_flow",
        "com_android_billingclient",
        "firebase_common_keep.xml",
        "firebase_crashlytics_keep.xml",
        "html_player_vast.js",
        "omsdk",
        "omid_session_client",
        "sdk_imaging_",
        "sdk_pay_",
        "ministry_of_digital_",
        "rootca_ssl_rsa2022",
        "applovin_",
        "mbridge_",
        "com_facebook_",
        "smaato_",
        "ironsource_",
        "fyber_",
        "iap_float_",
        "ia_",
        "bigo_",
        "tt_",
        "pob_",
        "tappx_",
        "ogury_",
        "moloco_",
    )
    return adAssetPatterns.any { path.contains(it, ignoreCase = true) }
}