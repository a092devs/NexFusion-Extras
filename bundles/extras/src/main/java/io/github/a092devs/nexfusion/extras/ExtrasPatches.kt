package io.github.a092devs.nexfusion.extras

import io.github.a092devs.nexfusion.AppPatchInfo
import io.github.a092devs.nexfusion.PatchBundle
import io.github.a092devs.nexfusion.extras.adobescan.AdobeScanPatches
import io.github.a092devs.nexfusion.extras.capcut.CapCutPatches
import io.github.a092devs.nexfusion.extras.idm.IDMPatches
import io.github.a092devs.nexfusion.extras.jiohotstar.JioHotstarPatches
import io.github.a092devs.nexfusion.extras.nokoprint.NokoPrintPatches
import io.github.a092devs.nexfusion.extras.primevideo.PrimeVideoPatches
import io.github.a092devs.nexfusion.extras.readera.ReadEraPatches
import io.github.a092devs.nexfusion.extras.telegram.TelegramPatches
import io.github.a092devs.nexfusion.extras.truecaller.TruecallerPatches
import io.github.a092devs.nexfusion.extras.whatsapp.WhatsAppPatches
import io.github.a092devs.nexfusion.extras.wpsoffice.WPSOfficePatches

class ExtrasPatches : PatchBundle {
    override val apps: List<AppPatchInfo>
        get() = listOf(
            AppPatchInfo(
                appName = "NokoPrint",
                packageName = "com.nokoprint",
                patches = NokoPrintPatches,
            ),
            AppPatchInfo(
                appName = "ReadEra",
                packageName = "org.readera",
                patches = ReadEraPatches,
            ),
            AppPatchInfo(
                appName = "Prime Video",
                packageName = "com.amazon.avod.thirdpartyclient",
                patches = PrimeVideoPatches,
            ),
            AppPatchInfo(
                appName = "Truecaller",
                packageName = "com.truecaller",
                patches = TruecallerPatches,
            ),
            AppPatchInfo(
                appName = "WPS Office",
                packageName = "cn.wps.moffice_eng",
                patches = WPSOfficePatches,
            ),
            AppPatchInfo(
                appName = "JioHotstar",
                packageName = "in.startv.hotstar",
                patches = JioHotstarPatches,
            ),
            AppPatchInfo(
                appName = "Adobe Scan",
                packageName = "com.adobe.scan.android",
                patches = AdobeScanPatches,
            ),
            AppPatchInfo(
                appName = "1DM: Browser & Video Download",
                packageName = "idm.internet.download.manager",
                patches = IDMPatches,
            ),
            AppPatchInfo(
                appName = "CapCut",
                packageName = "com.lemon.lvoverseas",
                patches = CapCutPatches,
            ),
            AppPatchInfo(
                appName = "Telegram",
                packageName = "org.telegram.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "WhatsApp",
                packageName = "com.whatsapp",
                patches = WhatsAppPatches,
                appIconColor = 0x25D366,
            ),
        )
}
