package io.github.a092devs.nexfusion.extras

import io.github.a092devs.nexfusion.AppPatchInfo
import io.github.a092devs.nexfusion.AppTarget
import io.github.a092devs.nexfusion.PatchBundle
import io.github.a092devs.nexfusion.extras.adobescan.AdobeScanPatches
import io.github.a092devs.nexfusion.extras.alarmy.AlarmyPatches
import io.github.a092devs.nexfusion.extras.apkmirrorinstaller.APKMirrorInstallerPatches
import io.github.a092devs.nexfusion.extras.batteryguru.BatteryGuruPatches
import io.github.a092devs.nexfusion.extras.brave.BravePatches
import io.github.a092devs.nexfusion.extras.chesscom.ChessComPatches
import io.github.a092devs.nexfusion.extras.cloudflare.CloudflareWarpPatches
import io.github.a092devs.nexfusion.extras.crunchyroll.CrunchyrollPatches
import io.github.a092devs.nexfusion.extras.discord.DiscordPatches
import io.github.a092devs.nexfusion.extras.facebook.FacebookPatches
import io.github.a092devs.nexfusion.extras.facebooklite.FacebookLitePatches
import io.github.a092devs.nexfusion.extras.idm.IDMPatches
import io.github.a092devs.nexfusion.extras.instagram.InstagramPatches
import io.github.a092devs.nexfusion.extras.jiohotstar.JioHotstarPatches
import io.github.a092devs.nexfusion.extras.life360.Life360Patches
import io.github.a092devs.nexfusion.extras.linkedin.LinkedInPatches
import io.github.a092devs.nexfusion.extras.macrodroid.MacroDroidPatches
import io.github.a092devs.nexfusion.extras.nokoprint.NokoPrintPatches
import io.github.a092devs.nexfusion.extras.pinterest.PinterestPatches
import io.github.a092devs.nexfusion.extras.playstore.PlayStorePatches
import io.github.a092devs.nexfusion.extras.primevideo.PrimeVideoPatches
import io.github.a092devs.nexfusion.extras.protonvpn.ProtonVpnPatches
import io.github.a092devs.nexfusion.extras.pulseapp.PulseAppPatches
import io.github.a092devs.nexfusion.extras.pydroid3.Pydroid3Patches
import io.github.a092devs.nexfusion.extras.readera.ReadEraPatches
import io.github.a092devs.nexfusion.extras.sofascore.SofascorePatches
import io.github.a092devs.nexfusion.extras.tdm.TdmPatches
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
                appName = "1.1.1.1",
                packageName = "com.cloudflare.onedotonedotonedotone",
                patches = CloudflareWarpPatches,
                targets = listOf(AppTarget("6.32")),
            ),
            AppPatchInfo(
                appName = "1DM: Browser & Video Download",
                packageName = "idm.internet.download.manager",
                patches = IDMPatches,
                targets = listOf(AppTarget("20.0")),
            ),
            AppPatchInfo(
                appName = "Adobe Scan",
                packageName = "com.adobe.scan.android",
                patches = AdobeScanPatches,
                targets = listOf(
                    AppTarget("26.12.14"),
                    AppTarget("26.12.04"),
                    AppTarget("26.09.25"),
                ),
            ),
            AppPatchInfo(
                appName = "Alarmy",
                packageName = "droom.sleepIfUCan",
                patches = AlarmyPatches,
                targets = listOf(
                    AppTarget("26.44.3"),
                    AppTarget("26.42.0"),
                ),
            ),
            AppPatchInfo(
                appName = "APKMirror Installer",
                packageName = "com.apkmirror.helper.prod",
                patches = APKMirrorInstallerPatches,
                targets = listOf(
                    AppTarget("3.0.2 (44-17ea75d)"),
                    AppTarget("2.0.3 (41-d04e542)"),
                ),
            ),
            AppPatchInfo(
                appName = "AyuGram",
                packageName = "com.radolyn.ayugram",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Battery Guru",
                packageName = "com.paget96.batteryguru",
                patches = BatteryGuruPatches,
                targets = listOf(
                    AppTarget("2.5.1.5"),
                    AppTarget("2.5.1.4"),
                    AppTarget("2.5.1.3"),
                ),
            ),
            AppPatchInfo(
                appName = "Brave Browser",
                packageName = "com.brave.browser",
                patches = BravePatches,
            ),
            AppPatchInfo(
                appName = "Chess.com",
                packageName = "com.chess",
                patches = ChessComPatches,
                targets = listOf(AppTarget("4.10.40-googleplay")),
                appIconColor = 0x81B64C,
            ),
            AppPatchInfo(
                appName = "Cherrygram",
                packageName = "uz.unnarsx.cherrygram",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.2")),
            ),
            AppPatchInfo(
                appName = "Crunchyroll",
                packageName = "com.crunchyroll.crunchyroid",
                patches = CrunchyrollPatches,
                targets = listOf(
                    AppTarget("3.132.2"),
                    AppTarget("3.132.1"),
                    AppTarget("3.131.0"),
                    AppTarget("3.130.2"),
                    AppTarget("3.126.0"),
                    AppTarget("3.117.0"),
                ),
            ),
            AppPatchInfo(
                appName = "Discord",
                packageName = "com.discord",
                patches = DiscordPatches,
                targets = listOf(
                    AppTarget("359.24 - Stable"),
                    AppTarget("359.20 - Stable"),
                    AppTarget("358.15 - Stable"),
                    AppTarget("357.17 - Stable"),
                    AppTarget("351.11 - Stable"),
                ),
            ),
            AppPatchInfo(
                appName = "entinyGram",
                packageName = "ua.entaytion.entinygram",
                patches = TelegramPatches,
                targets = listOf(
                    AppTarget("13.4.6-9e99476"),
                    AppTarget("13.4.6-c402281"),
                    AppTarget("13.4.6-71ffa46"),
                    AppTarget("13.4.0-b68565d"),
                    AppTarget("13.2.2-04f4ca5"),
                ),
            ),
            AppPatchInfo(
                appName = "exteraGram",
                packageName = "com.exteragram.messenger",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.2")),
            ),
            AppPatchInfo(
                appName = "exteraGram Beta",
                packageName = "com.exteragram.messenger.beta",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Facebook",
                packageName = "com.facebook.katana",
                patches = FacebookPatches,
                targets = listOf(AppTarget("591.1.0.61.56")),
            ),
            AppPatchInfo(
                appName = "Facebook Lite",
                packageName = "com.facebook.lite",
                patches = FacebookLitePatches,
                targets = listOf(AppTarget("544.0.0.11.106")),
                appIconColor = 0x1877F2,
            ),
            AppPatchInfo(
                appName = "ForkClient",
                packageName = "org.forkclient.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Forkgram",
                packageName = "org.forkgram.messenger",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.3.0")),
            ),
            AppPatchInfo(
                appName = "Forkgram Beta",
                packageName = "org.forkclient.messenger.beta",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.7.0")),
            ),
            AppPatchInfo(
                appName = "Forkgram Classic",
                packageName = "org.forkgram.classic",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.3.1.0")),
            ),
            AppPatchInfo(
                appName = "Google Play Store",
                packageName = "com.android.vending",
                patches = PlayStorePatches,
                targets = listOf(
                    AppTarget("55.1.15-34 [0] [PR] 1047245551"),
                    AppTarget("55.1.11-34 [0] [PR] 1043531870"),
                    AppTarget("54.9.11-34 [0] [PR] 1037598933"),
                ),
            ),
            AppPatchInfo(
                appName = "Heart Rate Monitor",
                packageName = "heartratemonitor.heartrate.pulse.pulseapp",
                patches = PulseAppPatches,
                targets = listOf(AppTarget("1.7.7")),
            ),
            AppPatchInfo(
                appName = "iMe",
                packageName = "com.iMe.android",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.2")),
            ),
            AppPatchInfo(
                appName = "Instagram",
                packageName = "com.instagram.android",
                patches = InstagramPatches,
                targets = listOf(
                    AppTarget("460.0.0.45.74"),
                    AppTarget("459.1.0.56.68"),
                    AppTarget("458.0.0.58.163"),
                    AppTarget("457.0.0.55.73"),
                    AppTarget("456.0.0.53.78"),
                ),
            ),
            AppPatchInfo(
                appName = "JioHotstar",
                packageName = "in.startv.hotstar",
                patches = JioHotstarPatches,
                targets = listOf(
                    AppTarget("26.12.21.1"),
                    AppTarget("26.12.07.1"),
                    AppTarget("26.11.23.1"),
                    AppTarget("26.11.09.1"),
                ),
            ),
            AppPatchInfo(
                appName = "Life360",
                packageName = "com.life360.android.safetymapd",
                patches = Life360Patches,
                targets = listOf(
                    AppTarget("26.48.0"),
                ),
            ),
            AppPatchInfo(
                appName = "LinkedIn",
                packageName = "com.linkedin.android",
                patches = LinkedInPatches,
                targets = listOf(
                    AppTarget("4.1.1288"),
                    AppTarget("4.1.1286"),
                    AppTarget("4.1.1285"),
                    AppTarget("4.1.1283"),
                    AppTarget("4.1.1280"),
                    AppTarget("4.1.1261"),
                ),
            ),
            AppPatchInfo(
                appName = "MacroDroid",
                packageName = "com.arlosoft.macrodroid",
                patches = MacroDroidPatches,
                targets = listOf(
                    AppTarget("6.3.6"),
                    AppTarget("6.2.9"),
                ),
            ),
            AppPatchInfo(
                appName = "Momogram",
                packageName = "nekox.messenger.broken",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nagram",
                packageName = "xyz.nextalone.nagram",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.2")),
            ),
            AppPatchInfo(
                appName = "Nagram X Fork",
                packageName = "fork.risin42.nagramx",
                patches = TelegramPatches,
                targets = listOf(
                    AppTarget("13.4.6-7ef6131"),
                    AppTarget("13.4.6-0be7a85"),
                ),
            ),
            AppPatchInfo(
                appName = "Nagram X Turbo",
                packageName = "nu.gpu.nagramxturbo",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nekogram",
                packageName = "tw.nekomimi.nekogram",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.4")),
            ),
            AppPatchInfo(
                appName = "NekoX",
                packageName = "nekox.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Nicegram",
                packageName = "app.nicegram",
                patches = TelegramPatches,
                targets = listOf(AppTarget("1.66.1")),
            ),
            AppPatchInfo(
                appName = "NokoPrint",
                packageName = "com.nokoprint",
                patches = NokoPrintPatches,
                targets = listOf(
                    AppTarget("5.32.0"),
                    AppTarget("5.30.10"),
                    AppTarget("5.30.8"),
                    AppTarget("5.28.8"),
                ),
            ),
            AppPatchInfo(
                appName = "OctoGram",
                packageName = "it.octogram.android",
                patches = TelegramPatches,
                targets = listOf(AppTarget("3.6.1 Beta 2")),
            ),
            AppPatchInfo(
                appName = "OwlGram",
                packageName = "it.owlgram.android",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Pinterest",
                packageName = "com.pinterest",
                patches = PinterestPatches,
                targets = listOf(AppTarget("14.47.0")),
            ),
            AppPatchInfo(
                appName = "Plus Messenger",
                packageName = "org.telegram.plus",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.3.0")),
            ),
            AppPatchInfo(
                appName = "Prime Video",
                packageName = "com.amazon.avod.thirdpartyclient",
                patches = PrimeVideoPatches,
                targets = listOf(
                    AppTarget("3.0.485.4147"),
                    AppTarget("3.0.485.3047"),
                    AppTarget("3.0.484.2547"),
                    AppTarget("3.0.483.2247"),
                    AppTarget("3.0.482.2147"),
                    AppTarget("3.0.470.1047"),
                ),
            ),
            AppPatchInfo(
                appName = "Proton VPN",
                packageName = "ch.protonvpn.android",
                patches = ProtonVpnPatches,
                targets = listOf(
                    AppTarget("5.22.38.0"),
                    AppTarget("5.22.3.0"),
                    AppTarget("5.21.57.0"),
                ),
            ),
            AppPatchInfo(
                appName = "Pydroid 3",
                packageName = "ru.iiec.pydroid3",
                patches = Pydroid3Patches,
                targets = listOf(
                    AppTarget("8.72_arm64"),
                    AppTarget("8.6_arm64"),
                ),
            ),
            AppPatchInfo(
                appName = "ReadEra",
                packageName = "org.readera",
                patches = ReadEraPatches,
                targets = listOf(
                    AppTarget("26.11.06+2360"),
                    AppTarget("26.05.20+2300"),
                ),
            ),
            AppPatchInfo(
                appName = "Sofascore",
                packageName = "com.sofascore.results",
                patches = SofascorePatches,
                targets = listOf(
                    AppTarget("26.12.07"),
                    AppTarget("26.11.23"),
                    AppTarget("26.08.18"),
                ),
            ),
            AppPatchInfo(
                appName = "TDM",
                packageName = "com.tdm.manager",
                patches = TdmPatches,
                targets = listOf(AppTarget("2.2.4")),
            ),
            AppPatchInfo(
                appName = "Telega",
                packageName = "ru.dahl.messenger",
                patches = TelegramPatches,
            ),
            AppPatchInfo(
                appName = "Telegram",
                packageName = "org.telegram.messenger",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.6")),
            ),
            AppPatchInfo(
                appName = "Telegram Beta",
                packageName = "org.telegram.messenger.beta",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.5")),
            ),
            AppPatchInfo(
                appName = "Telegram Web",
                packageName = "org.telegram.messenger.web",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.4.6")),
            ),
            AppPatchInfo(
                appName = "Telegraph",
                packageName = "ir.ilmili.telegraph",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.2.2.2")),
            ),
            AppPatchInfo(
                appName = "TikTok",
                packageName = "com.zhiliaoapp.musically",
                patches = TikTokPatches,
                targets = listOf(
                    AppTarget("48.3.3"),
                    AppTarget("47.9.3"),
                ),
            ),
            AppPatchInfo(
                appName = "TikTok (Trill)",
                packageName = "com.ss.android.ugc.trill",
                patches = TikTokPatches,
                targets = listOf(
                    AppTarget("48.3.3"),
                    AppTarget("47.9.3"),
                ),
            ),
            AppPatchInfo(
                appName = "TikTok Lite",
                packageName = "com.tiktok.lite.go",
                patches = TikTokLitePatches,
                targets = listOf(AppTarget("47.6.51")),
            ),
            AppPatchInfo(
                appName = "Truecaller",
                packageName = "com.truecaller",
                patches = TruecallerPatches,
                targets = listOf(
                    AppTarget("26.49.9"),
                    AppTarget("26.46.7"),
                ),
            ),
            AppPatchInfo(
                appName = "Turrit",
                packageName = "org.telegram.group",
                patches = TelegramPatches,
                targets = listOf(AppTarget("1.9.0.5.0")),
            ),
            AppPatchInfo(
                appName = "WhatsApp",
                packageName = "com.whatsapp",
                patches = WhatsAppPatches,
                targets = listOf(
                    AppTarget("2.26.49.97"),
                    AppTarget("2.26.49.93"),
                    AppTarget("2.26.49.80"),
                    AppTarget("2.26.48.78"),
                ),
            ),
            AppPatchInfo(
                appName = "WhatsApp Business",
                packageName = "com.whatsapp.w4b",
                patches = WhatsAppPatches,
                targets = listOf(AppTarget("2.26.48.78")),
            ),
            AppPatchInfo(
                appName = "WPS Office",
                packageName = "cn.wps.moffice_eng",
                patches = WPSOfficePatches,
                targets = listOf(
                    AppTarget("26.11.2"),
                    AppTarget("26.11.1"),
                ),
            ),
            AppPatchInfo(
                appName = "X",
                packageName = "com.twitter.android",
                patches = TwitterPatches,
                targets = listOf(
                    AppTarget("12.54.4-prod.01"),
                    AppTarget("12.54.3-prod.01"),
                    AppTarget("12.54.2-prod.01"),
                    AppTarget("12.53.0-prod.01"),
                    AppTarget("12.52.0-prod.01"),
                    AppTarget("12.48.1-prod.01"),
                    AppTarget("12.19.1-release.0"),
                ),
            ),
            AppPatchInfo(
                appName = "X Plus",
                packageName = "com.xplus.messenger",
                patches = TelegramPatches,
                targets = listOf(AppTarget("13.3.2")),
            ),
        )
}
