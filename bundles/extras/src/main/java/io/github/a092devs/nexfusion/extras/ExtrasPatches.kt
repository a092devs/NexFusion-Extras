package io.github.a092devs.nexfusion.extras

import io.github.a092devs.nexfusion.AppPatchInfo
import io.github.a092devs.nexfusion.PatchBundle
import io.github.a092devs.nexfusion.extras.adobescan.AdobeScanPatches
import io.github.a092devs.nexfusion.extras.capcut.CapCutPatches
import io.github.a092devs.nexfusion.extras.cloudflare.CloudflareWarpPatches
import io.github.a092devs.nexfusion.extras.crunchyroll.CrunchyrollPatches
import io.github.a092devs.nexfusion.extras.discord.DiscordPatches
import io.github.a092devs.nexfusion.extras.facebook.FacebookPatches
import io.github.a092devs.nexfusion.extras.idm.IDMPatches
import io.github.a092devs.nexfusion.extras.instagram.InstagramPatches
import io.github.a092devs.nexfusion.extras.jiohotstar.JioHotstarPatches
import io.github.a092devs.nexfusion.extras.linkedin.LinkedInPatches
import io.github.a092devs.nexfusion.extras.messenger.MessengerPatches
import io.github.a092devs.nexfusion.extras.nokoprint.NokoPrintPatches
import io.github.a092devs.nexfusion.extras.pinterest.PinterestPatches
import io.github.a092devs.nexfusion.extras.primevideo.PrimeVideoPatches
import io.github.a092devs.nexfusion.extras.protonvpn.ProtonVpnPatches
import io.github.a092devs.nexfusion.extras.pydroid3.Pydroid3Patches
import io.github.a092devs.nexfusion.extras.readera.ReadEraPatches
import io.github.a092devs.nexfusion.extras.telegram.TelegramPatches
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
                appName = "Telegram Web",
                packageName = "org.telegram.messenger.web",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Telegram Beta",
                packageName = "org.telegram.messenger.beta",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Plus Messenger",
                packageName = "org.telegram.plus",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Cherrygram",
                packageName = "uz.unnarsx.cherrygram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "exteraGram",
                packageName = "com.exteragram.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "exteraGram Beta",
                packageName = "com.exteragram.messenger.beta",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "AyuGram",
                packageName = "com.radolyn.ayugram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Forkgram",
                packageName = "org.forkgram.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "ForkClient",
                packageName = "org.forkclient.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nekogram",
                packageName = "tw.nekomimi.nekogram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "NekoX",
                packageName = "nekox.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nagram",
                packageName = "xyz.nextalone.nagram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nagram X Fork",
                packageName = "fork.risin42.nagramx",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Momogram",
                packageName = "nekox.messenger.broken",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "iMe",
                packageName = "com.iMe.android",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nicegram",
                packageName = "app.nicegram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Telegraph",
                packageName = "ir.ilmili.telegraph",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Turrit",
                packageName = "org.telegram.group",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "OctoGram",
                packageName = "it.octogram.android",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "OwlGram",
                packageName = "it.owlgram.android",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Telega",
                packageName = "ru.dahl.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "X Plus",
                packageName = "com.xplus.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "WhatsApp",
                packageName = "com.whatsapp",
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
                appName = "Facebook",
                packageName = "com.facebook.katana",
                patches = FacebookPatches,
            ),
            AppPatchInfo(
                appName = "Messenger",
                packageName = "com.facebook.orca",
                patches = MessengerPatches,
            ),
            AppPatchInfo(
                appName = "Pydroid 3",
                packageName = "ru.iiec.pydroid3",
                patches = Pydroid3Patches,
            ),
        )
}
