<div align="center">
  <img src="assets/icon.png" width="128" height="128" alt="NexFusion-Extras Logo" />
  <h1>NexFusion-Extras</h1>
  <p><strong>Modular runtime bytecode patch bundles (.nxb) for NexFusion and LSPosed.</strong></p>
  <p>
    <a href="https://github.com/a092devs/NexFusion-Extras/releases"><img src="https://img.shields.io/github/v/release/a092devs/NexFusion-Extras?style=flat&color=1f6feb&labelColor=21262d&logo=github&label=Release" alt="Latest Release" /></a>
    <img src="https://img.shields.io/badge/Format-.nxb%20(Signed%20APK)-8957e5?style=flat&labelColor=21262d" alt="Format: .nxb" />
    <img src="https://img.shields.io/badge/LSPosed-API%20101%2F102-8957e5?style=flat&labelColor=21262d" alt="LSPosed API 101/102" />
    <img src="https://img.shields.io/badge/Targets-19%20Applications-238636?style=flat&labelColor=21262d" alt="Targets: 19 Applications" />
    <img src="https://img.shields.io/badge/Icon-Hardware%20Silicon%20Matrix-1f6feb?style=flat&labelColor=21262d" alt="Hardware Silicon Matrix" />
    <a href="https://t.me/NexFusion"><img src="https://img.shields.io/badge/Telegram%20Channel-@NexFusion-2f81f7?style=flat&labelColor=21262d&logo=telegram&logoColor=white" alt="Telegram Channel" /></a>
    <a href="https://t.me/a092devs"><img src="https://img.shields.io/badge/Telegram-@a092devs-2f81f7?style=flat&labelColor=21262d&logo=telegram&logoColor=white" alt="Telegram Support" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-d29922?style=flat&labelColor=21262d" alt="GPL-3.0" /></a>
    <a href="https://scorecard.dev/viewer/?uri=github.com/a092devs/NexFusion-Extras"><img src="https://api.scorecard.dev/projects/github.com/a092devs/NexFusion-Extras/badge" alt="OpenSSF Scorecard" /></a>
  </p>
  <p>
    <a href="#-getting-started">🚀 Getting Started</a> •
    <a href="#-core-architecture--design">⚡ Architecture</a> •
    <a href="#-bundle-structure--contract">📦 Bundle Contract</a> •
    <a href="#-curated-patch-bundles--supported-applications">🧩 Supported Apps</a> •
    <a href="#-building-from-source">🛠️ Building</a>
  </p>
</div>

---

## 📖 Overview

**NexFusion-Extras** provides modular runtime bytecode patches packaged into `.nxb` bundles for the [NexFusion](https://github.com/a092devs/NexFusion) root + LSPosed manager ecosystem.

Unlike traditional patching tools that decompile, modify, re-sign, and reinstall target APKs, **NexFusion patches execute entirely in-memory at process startup**:

- 🔒 **Zero APK Tampering:** Target applications remain official, unaltered on disk, and preserve their authentic Play Store signatures and Play Protect integrity.
- ⚡ **Dynamic DexKit Interception:** Obfuscated classes, methods, and fields are resolved at process startup via bytecode pattern analysis and string fingerprinting.
- 🛡️ **Fail-Safe Isolation:** Hooks execute with comprehensive `runCatching` safeguards, ensuring target apps remain stable and functional even if non-critical symbols change across updates.
- 📦 **Containerized `.nxb` Bundles:** Patches are packaged into signed `.nxb` APK containers loaded directly into process memory without requiring APK installation.

> [!IMPORTANT]
> - **Runtime-Only Architecture:** Patches run purely in-memory via LSPosed (API 101/102). Target APK files are never modified, re-signed, or repackaged.
> - **Trusted Sources:** Bytecode executes within target application processes. Always install patch bundles from trusted developers and verified repositories.
> - **Integrity Guarantee:** Banking, payment, and security-critical applications are deliberately excluded from patch targets.

---

## 🚀 Getting Started

1. **📥 Install NexFusion:** Download and install the manager from [NexFusion Releases](https://github.com/a092devs/NexFusion/releases).
2. **🛡️ Configure LSPosed:** Enable the **NexFusion** module in LSPosed and add your desired target applications to its scope.
3. **📦 Install Patch Bundles:** Open NexFusion → **Patches** tab → **Add Source**, enter `a092devs/NexFusion-Extras`, and tap **Install** on `NexFusion Extras`.
4. **⚙️ Toggle Desired Patches:** Open the **Home** tab, tap any target application card, and enable your preferred runtime hooks.
5. **🔄 Apply & Restart:** Tap **Force Stop** or use the 1-tap **App Info** shortcut to restart the target application and let LSPosed attach the updated bytecode hooks.

---

## ⚡ Core Architecture & Design

<details>
<summary><b>1. 🔍 Feature Detection Over Hardcoded Offsets</b></summary>
<br>

Patches locate target bytecode dynamically using DexKit pattern analysis, opcodes, and string references rather than fragile hardcoded class names or method offsets. This ensures robust resilience across minor and major application updates.
</details>

<details>
<summary><b>2. 🛡️ Fault-Tolerant Hook Lifecycle</b></summary>
<br>

Every hook registration is isolated within safe runtime execution boundaries. If an obfuscated symbol cannot be resolved due to an unexpected upstream UI rewrite, only the specific affected feature degrades gracefully — preventing application crashes.
</details>

<details>
<summary><b>3. 🎯 Dynamic Compatibility</b></summary>
<br>

Every target in `NexFusion Extras` uses dynamic runtime resolution across app updates without artificial version locks, with full English and Simplified Chinese (`values-zh-rCN`) patch localization.
</details>

---

## 📦 Bundle Structure & Contract

<details>
<summary><b>View Bundle Specification & Manifest Contract</b></summary>
<br>

A `.nxb` file is a signed APK container loaded directly into process memory by NexFusion. The manager inspects the following `meta-data` entries from the bundle's `AndroidManifest.xml`:

| `meta-data` Key | Value Type | Description |
|---|---|---|
| `nexfusion.bundle.entry` | FQCN Class | Class implementing `io.github.a092devs.nexfusion.PatchBundle` (entry point) |
| `nexfusion.bundle.apiVersion` | Integer | Patcher API version the bundle was compiled against (e.g. `1`) |
| `nexfusion.bundle.author` | String | Bundle author displayed in the NexFusion manager |
| `nexfusion.bundle.description` | `@string` | String resource describing the bundle's capabilities |
| `nexfusion.bundle.compatibilitySeries` | String | Compatible manager compatibility series (e.g. `3.6`) |
| `nexfusion.bundle.minManagerVersion` | String | Minimum required manager version |
| `nexfusion.bundle.maxManagerVersion` | String | Maximum supported manager version (or empty for forward compatibility) |

### Manifest Contract & Resource Isolation
- **Entry Point:** The entry class implements `io.github.a092devs.nexfusion.PatchBundle`, returning the list of supported applications (`AppPatchInfo`).
- **Resource Partitioning:** Custom UI resources are assigned dedicated package IDs (`0x02`–`0x7e`, never the application ID `0x7f`) to prevent resource collision when multiple bundles hook into the same process.

</details>

---

## 🧩 Curated Patch Bundles & Supported Applications

### Curated Distributions

- **`NexFusion-Extras`:** Extended runtime patch distribution covering **24 supported application targets**:
  - 🎥 **Video, Streaming & Media:** Prime Video, JioHotstar, CapCut, Crunchyroll
  - 📄 **Productivity, Reading & Utilities:** NokoPrint, WPS Office, ReadEra, Adobe Scan, 1DM, Proton VPN, 1.1.1.1, Pydroid 3
  - 💬 **Social & Communication:** Instagram, X (Twitter), LinkedIn, Pinterest, Discord, Truecaller, Telegram (+ 20 client variants), WhatsApp, TikTok, TikTok Lite, Facebook, Messenger

---

### Supported Applications Matrix

<details>
<summary><b>🎥 Streaming & Video (4 Targets)</b> — <i>Prime Video, JioHotstar, CapCut, Crunchyroll</i></summary>
<br>

| Application | Package Identifier | Key Patch Capabilities |
|---|---|---|
| **Prime Video** | `com.amazon.avod.thirdpartyclient` | Skip ads (forces legacy player & returns empty ad plan), Disable AI (Alexa+ chat & companion mode), Block analytics & tracking (Amazon Minerva), Disable auto-updates, Hide device identifiers. |
| **JioHotstar** | `in.startv.hotstar` | Premium unlock, Remove ads (live ads, SGAI prefetcher, ad-cue processing), Enable screenshots (`FLAG_SECURE` & `SurfaceView`), Force HDR10, Bypass signature check, Enable screen mirroring, Disable notification permission prompt. |
| **CapCut** | `com.lemon.lvoverseas` | Unlock Premium (VIP/Pro subscription gates), Remove Watermark (export without watermark or outro), Bypass Signature Check (Godzilla hook detection & error toast), Neutralize Play Billing, Block Telemetry & Trackers. |
| **Crunchyroll** | `com.crunchyroll.crunchyroid` | Onmitsu runtime suite: Picture-in-Picture, ASS subtitle style & margin override, player gestures, playback speed, auto-skip segments, seek interval, controls auto-hide timeout, Up Next banner window, player preference defaults, remaining time toggle, aspect mode cycle & persistence, screen & orientation lock, keep screen awake, hide maturity rating overlay, hide Cast, hide feed & show promos, suppress modals & prompts, allow screenshots, skip animated splash, disable background services, suppress bloat workers, proxy token requests, and offline playback loop fix. |

</details>

<details>
<summary><b>📄 Productivity, Reading & Utilities (8 Targets)</b> — <i>NokoPrint, WPS Office, ReadEra, Adobe Scan, 1DM, Proton VPN, 1.1.1.1, Pydroid 3</i></summary>
<br>

| Application | Package Identifier | Key Patch Capabilities |
|---|---|---|
| **NokoPrint** | `com.nokoprint` | Block Ads (banner, interstitial, rewarded, and Play anti-tamper exit checks), Block Trackers, Remove Extra Files, Remove Extra Stores, Stop Background Sync, Printer-Compatible Connections, Skip Welcome Screen. |
| **WPS Office** | `cn.wps.moffice_eng` | Unlock Premium & VIP, MicroG Auth & Play Services Bypass. |
| **ReadEra** | `org.readera` | Remove nags (Go to Premium toolbar promo & upgrade prompts), Background listening (prevents TTS pause on background ping checks). |
| **Adobe Scan** | `com.adobe.scan.android` | Remove Ads and Tracking (InMobi, Adobe Growth/AJO, Facebook SDK, Firebase Performance, Crashlytics), Remove Attribution, Remove Login (Adobe Auth & IMS sign-in gates), Use System Font. |
| **1DM: Browser & Video Download** | `idm.internet.download.manager` | Remove ads and promotions (banner, interstitial, Appodeal SDK, consent gates), Remove 1DM+ promotions (Install 1DM+ banner, Shoppers Search button, offer strip, upgrade drawer row), Rename to IDM+. |
| **Proton VPN** | `ch.protonvpn.android` | Suppress upgrade prompts, unlock NetShield UI toggles, enable Guest Mode, disable telemetry and observability background workers. |
| **1.1.1.1** | `com.cloudflare.onedotonedotonedotone` | Spoof WARP+ Unlimited account tier in UI, disable telemetry, and optionally bypass SSL certificate pinning. |
| **Pydroid 3** | `ru.iiec.pydroid3` | Unlock Premium features, disable Firebase Analytics tracking, and apply AMOLED dark theme. |

</details>

<details>
<summary><b>💬 Social & Communication (12 Targets)</b> — <i>Instagram, X (Twitter), LinkedIn, Pinterest, Discord, Truecaller, Telegram, WhatsApp, TikTok, TikTok Lite, Facebook, Messenger</i></summary>
<br>

| Application | Package Identifier | Key Patch Capabilities |
|---|---|---|
| **Instagram** | `com.instagram.android` | **NexFusion** media downloader (posts, carousels, Reels, Stories, Highlights, profile pictures) with modern card-style Download Options UI, custom save directory, per-username subfolders, and timestamp naming; sponsored post, Reels, and Story ad removal; anonymous Story, Live, DM, and disappearing media viewing; always show full captions; disable swipe to camera; hide Notes tray; disable repost button; hide community notes; remove space under tab bar; Reels auto-scroll; rounded post corners; ask before refresh; upload Instants from gallery; fake GPS location spoofing; tracking link sanitizer; ghost mode & block screenshot detection. |
| **X (Twitter)** | `com.twitter.android` | Promoted post and ad removal; video and GIF download unlock; sanitize share links; disable timeline auto-refresh; bypass Compose sensitive media blur; block outdated-app prompts; telemetry blocking; Premium upsell removal. |
| **LinkedIn** | `com.linkedin.android` | Anonymous profile viewing; 1-tap media downloader for photos, carousels, and MP4 videos; sanitize copy and share links; bypass `safety/go` redirects; hide suggested posts, promoted jobs, and Premium upsell banners; feed filters; Material You dynamic palette; suppress tracking telemetry. |
| **Pinterest** | `com.pinterest` | Download highest-quality images and videos (closeup action button & overflow menu); remove sponsored pins and collapse ad views; sanitize shared & copied links; neutralize advertising ID; disable AppsFlyer tracking; suppress email confirmation dialogs; hide comments; hide search history. |
| **Discord** | `com.discord` | Revenge client mod loader (`revenge.min.js`) with non-blocking cached startup, JS-to-Native `RevengeBridge`, custom themes, custom fonts, Android 12+ Material You system colors, repackaged resource package fix, and React Native developer support. |
| **Truecaller** | `com.truecaller` | Enable Premium, Disable ads (banner, interstitial, Ads V2), Disable telemetry, Disable update prompts, Disable call button haptics. |
| **Telegram** | `org.telegram.messenger` | Local Premium, Disable sponsored messages, Allow content saving, Enable saving stories, Hide seen status, Hide typing status, Hide story views, Hide online status, Prevent secret media self-destruct, Boost download speed, Boost upload speed, Hide app update prompts. |
| **WhatsApp** | `com.whatsapp` | In-app NexFusion settings, Ghost mode, Freeze last seen, Hide typing & recording, Hide read receipts, Hide played receipts, Hide status view, Hide delivered ticks, Disable view once, Anti-disappearing messages, Block incoming calls, Download view once / status / profile photo, HD media quality, Media preview, Anti-revoke messages & statuses, Show edited message history, Delete for everyone anytime, Hide forwarded tag, Remove forward limit, Unlimited pinned chats, Show last seen and online, Translate chat & messages, Hide channels, Anti-ban & bootloader spoofer, Spoof Play Store installer. |
| **TikTok** | `com.zhiliaoapp.musically` / `com.ss.android.ugc.trill` | Download videos & images without watermark, Feed Ad Blocker & Content Filter, SIM & Region Bypass, Clean Share Links, Bypass Mandatory Login, Allow Screenshots, Show Seekbar, Remember Playback Speed, Stop Video Looping, Auto-Pause First Video, Force Auto Scroll, Video Fit Mode, Custom Offline Videos Limit, Show Exact Counts & Author Region, Remember Clear Display, High Refresh Rate Playback, System Font, Hide Coin & Rewards. |
| **TikTok Lite** | `com.tiktok.lite.go` | Download without watermark, Feed Ad Blocker & Content Filter, SIM & Region Bypass, Clean Share Links, Bypass Mandatory Login, Show Seekbar, Remember Playback Speed, Stop Video Looping, Auto-Pause First Video, Force Auto Scroll, Video Fit Mode, Suppress Popups & Prompts, Disable Watch History & Telemetry, Hide Coin & Rewards. |
| **Facebook** | `com.facebook.katana` | Facebook-styled in-app NexFusion settings, hide sponsored posts/reels/stories/Marketplace/search/profile ads, disable Audience Network & ad telemetry, hide suggested posts/AI posts/Reels/Stories tray, download photos/videos/Reels/Stories, anonymous story viewing & no reel watch history, hide typing & read receipts, sanitize links, external browser, AMOLED black theme, hide Reels tab & badges. |
| **Messenger** | `com.facebook.orca` | Hide read receipts & typing indicator, anonymous story viewing, save stories & voice messages, keep unsent messages, allow screenshots & block screenshot detection, keep chat pop-ups, fix chat head videos, send/view original quality photos, quiet mode notifications, disable analytics, hide People You May Know/stories/Meta AI/badges, longer notes, AMOLED dark theme, high refresh rate. |

</details>

---

## 🛠️ Building From Source

<details>
<summary><b>View Build Prerequisites & Commands</b></summary>
<br>

### Prerequisites
- JDK 21 (Temurin or OpenJDK) or JDK 25 LTS
- Android SDK with API 37 platform tools (configured via `ANDROID_HOME` or `local.properties`)

### Build Commands
```bash
# Clone the repository
git clone https://github.com/a092devs/NexFusion-Extras.git
cd NexFusion-Extras

# Run unit tests
./gradlew testDebugUnitTest

# Assemble all .nxb release bundles
./gradlew assembleBundle

# Assemble the Extras bundle specifically
./gradlew :bundles:extras:assembleBundle
```

The compiled bundles will be generated in `bundles/extras/build/outputs/bundle/*.nxb`.

</details>

---

## 🌐 Discovery & Release Pipeline

<details>
<summary><b>View Discovery Specification & CI/CD Pipeline</b></summary>
<br>

NexFusion discovers bundles through **patch sources**. A source can be configured as:
- **GitHub Release Source:** Repository `a092devs/NexFusion-Extras` whose latest release provides compiled `*.nxb` assets.
- **Direct Feed Source:** A JSON endpoint declaring bundle versions, download URLs, and metadata.

Automated releases are published via [`.github/workflows/release.yml`](.github/workflows/release.yml) and announced to `@nexfusion` via [`.github/workflows/telegram-publish.yml`](.github/workflows/telegram-publish.yml).

</details>

---

## 🤝 Contributing & Support

Community pull requests, bug reports, and feature requests are welcome!

- **Feedback & Feature Requests:** Contact [@a092devs](https://t.me/a092devs) on Telegram or open an issue on GitHub.
- **Community Pull Requests:** Fork the repository, create a feature branch, and open a pull request against `main` (CI automatically runs `testDebugUnitTest` and `assembleBundle` on all PRs).
- **Testing & Localization:** Ensure `./gradlew testDebugUnitTest` and `./gradlew :bundles:extras:assembleBundle` pass, and include both English (`values/patch_strings.xml`) and Simplified Chinese (`values-zh-rCN/patch_strings.xml`) strings for any new patches.
- All contributions must adhere to the runtime-only architecture (in-memory execution via LSPosed API 101/102, zero APK modification) and wrap hooks in `runCatching` safeguards.

---

## 📜 Credits & Acknowledgments

<details>
<summary><b>View Upstream & Open-Source Acknowledgments</b></summary>
<br>

NexFusion-Extras is developed and maintained by **a092devs**. We gratefully acknowledge the open-source projects and patch authors whose research and tools empower this bundle:

| Project / Author | Contribution |
|---|---|
| **[LSPosed](https://github.com/LSPosed/LSPosed)** | Core ART runtime hooking framework and official `libxposed` (API 101/102) |
| **[DexKit](https://luckypray.org/DexKit/en/)** | High-performance Dex bytecode pattern matching and opcode resolution |
| **[Morphe](https://morphe.software)** | Bytecode runtime hook patterns and fingerprint specifications |
| **Community Patch Authors** | Upstream patch implementations, reverse-engineering research, and open-source community contributions |

</details>

---

## 🌐 Translations

Patch names and descriptions are modularized into per-app XML files under `bundles/extras/src/main/res/values/` (for example `tiktok_patch_strings.xml`, `whatsapp_patch_strings.xml`, `telegram_patch_strings.xml`, `common_patch_strings.xml`).

To submit a new language:
1. Copy the desired `<app>_patch_strings.xml` (and `strings.xml`) into `bundles/extras/src/main/res/values-<lang>/`.
2. Translate the `<string>` values while keeping keys and format specifiers (`%s`, `%d`) unchanged.
3. Open a Pull Request — NexFusion automatically picks up the localized resources from the bundle.

---

## ⚠️ Disclaimer

This project is provided strictly for educational, research, and personal customization purposes. Modifying or hooking third-party applications at runtime may violate their Terms of Service and could result in unexpected behavior, account restrictions, or bans. **The author and contributors are not responsible or liable for any misuse, damage, data loss, or consequences resulting from the use of this software.** You use NexFusion-Extras entirely at your own risk.

---

## ⚖️ License

NexFusion-Extras is open-source software developed by **a092devs** and licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Third-party libraries, ported feature specifications, and upstream dependencies retain their respective licenses and attribution.
