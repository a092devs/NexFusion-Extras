package io.github.a092devs.nexfusion.extras

import io.github.a092devs.nexfusion.AppPatchInfo
import io.github.a092devs.nexfusion.PatchBundle
import io.github.a092devs.nexfusion.extras.adobescan.AdobeScanPatches
import io.github.a092devs.nexfusion.extras.cloudflare.CloudflareWarpPatches
import io.github.a092devs.nexfusion.extras.crunchyroll.CrunchyrollPatches
import io.github.a092devs.nexfusion.extras.discord.DiscordPatches
import io.github.a092devs.nexfusion.extras.idm.IDMPatches
import io.github.a092devs.nexfusion.extras.instagram.InstagramPatches
import io.github.a092devs.nexfusion.extras.linkedin.LinkedInPatches
import io.github.a092devs.nexfusion.extras.nokoprint.NokoPrintPatches
import io.github.a092devs.nexfusion.extras.pinterest.PinterestPatches
import io.github.a092devs.nexfusion.extras.protonvpn.ProtonVpnPatches
import io.github.a092devs.nexfusion.extras.pydroid3.Pydroid3Patches
import io.github.a092devs.nexfusion.extras.readera.ReadEraPatches
import io.github.a092devs.nexfusion.extras.tiktok.TikTokLitePatches
import io.github.a092devs.nexfusion.extras.tiktok.TikTokPatches
import io.github.a092devs.nexfusion.extras.truecaller.TruecallerPatches
import io.github.a092devs.nexfusion.extras.twitter.TwitterPatches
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
                appName = "WhatsApp",
                packageName = "com.whatsapp",
                patches = WhatsAppPatches,
            ),
            AppPatchInfo(
                appName = "WhatsApp Business",
                packageName = "com.whatsapp.w4b",
                patches = WhatsAppPatches,
            ),
            AppPatchInfo(
                appName = "Crunchyroll",
                packageName = "com.crunchyroll.crunchyroid",
                patches = CrunchyrollPatches,
            ),
            AppPatchInfo(
                appName = "Instagram",
                packageName = "com.instagram.android",
                patches = InstagramPatches,
            ),
            AppPatchInfo(
                appName = "LinkedIn",
                packageName = "com.linkedin.android",
                patches = LinkedInPatches,
            ),
            AppPatchInfo(
                appName = "Proton VPN",
                packageName = "ch.protonvpn.android",
                patches = ProtonVpnPatches,
            ),
            AppPatchInfo(
                appName = "1.1.1.1",
                packageName = "com.cloudflare.onedotonedotonedotone",
                patches = CloudflareWarpPatches,
            ),
            AppPatchInfo(
                appName = "X",
                packageName = "com.twitter.android",
                patches = TwitterPatches,
            ),
            AppPatchInfo(
                appName = "Discord",
                packageName = "com.discord",
                patches = DiscordPatches,
            ),
            AppPatchInfo(
                appName = "Pinterest",
                packageName = "com.pinterest",
                patches = PinterestPatches,
            ),
            AppPatchInfo(
                appName = "TikTok",
                packageName = "com.zhiliaoapp.musically",
                patches = TikTokPatches,
            ),
            AppPatchInfo(
                appName = "TikTok (Trill)",
                packageName = "com.ss.android.ugc.trill",
                patches = TikTokPatches,
            ),
            AppPatchInfo(
                appName = "TikTok Lite",
                packageName = "com.tiktok.lite.go",
                patches = TikTokLitePatches,
            ),
            AppPatchInfo(
                appName = "Pydroid 3",
                packageName = "ru.iiec.pydroid3",
                patches = Pydroid3Patches,
            ),
        )
}
