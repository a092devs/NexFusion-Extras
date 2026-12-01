<div align="center">
  <img src="assets/icon.png" width="128" height="128" alt="NexFusion Extras Logo" />
  <h1>NexFusion Extras</h1>
  <p><strong>Modular runtime bytecode patch bundles (.nxb) for NexFusion and LSPosed — Community-requested patches for additional applications.</strong></p>
  <p>
    <a href="https://github.com/a092devs/NexFusion-Extras/releases"><img src="https://img.shields.io/github/v/release/a092devs/NexFusion-Extras?style=flat&color=1f6feb&labelColor=21262d&logo=github&label=Release" alt="Latest Release" /></a>
    <img src="https://img.shields.io/badge/Format-.nxb%20(Signed%20APK)-8957e5?style=flat&labelColor=21262d" alt="Format: .nxb" />
    <img src="https://img.shields.io/badge/LSPosed-API%20101%2F102-8957e5?style=flat&labelColor=21262d" alt="LSPosed API 101/102" />
    <img src="https://img.shields.io/badge/Targets-10%20Applications-238636?style=flat&labelColor=21262d" alt="Targets: 10 Applications" />
    <img src="https://img.shields.io/badge/Icon-Hardware%20Silicon%20Matrix-1f6feb?style=flat&labelColor=21262d" alt="Hardware Silicon Matrix" />
    <a href="https://t.me/NexFusion"><img src="https://img.shields.io/badge/Telegram%20Channel-@NexFusion-2f81f7?style=flat&labelColor=21262d&logo=telegram&logoColor=white" alt="Telegram Channel" /></a>
    <a href="https://t.me/a092devs"><img src="https://img.shields.io/badge/Telegram-@a092devs-2f81f7?style=flat&labelColor=21262d&logo=telegram&logoColor=white" alt="Telegram Support" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-d29922?style=flat&labelColor=21262d" alt="GPL-3.0" /></a>
  </p>
  <p>
    <a href="#-getting-started">🚀 Getting Started</a> •
    <a href="#-supported-applications">📱 Supported Apps</a> •
    <a href="#-building-from-source">🛠️ Building</a> •
    <a href="#-contributing">🤝 Contributing</a>
  </p>
</div>

---

## 📖 Overview

**NexFusion Extras** provides modular runtime bytecode patches packaged into `.nxb` bundles for the [NexFusion](https://github.com/a092devs/NexFusion) root + LSPosed manager ecosystem.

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
3. **📦 Install Patch Bundles:** Open NexFusion → **Patches** tab. Add the **NexFusion Extras** source (`a092devs/NexFusion-Extras`) and tap **Install** on `NexFusion Extras`.
4. **⚙️ Toggle Desired Patches:** Open the **Home** tab, tap any target application card, and enable your preferred runtime hooks.
5. **🔄 Apply & Restart:** Tap **Force Stop** or use the 1-tap **App Info** shortcut to restart the target application and let LSPosed attach the updated bytecode hooks.

---

## 📱 Supported Applications

NexFusion Extras extends patch coverage with **10 additional applications** using **Dynamic** runtime hooking:

### 📄 Productivity & Documents

| Application | Package | Key Patches | Source |
|-------------|---------|-------------|--------|
| **NokoPrint** | `com.nokoprint` | Block Ads, Block Trackers, Printer-Compatible Connections, Remove Extra Files/Stores, Skip Welcome Screen, Stop Background Sync | `kveld9/kveld-extra-morphe-patches` |
| **WPS Office** | `cn.wps.moffice_eng` | Unlock Premium & VIP, MicroG Auth & Play Services Bypass | `HaiGH-Space/morphe-patches` |
| **ReadEra** | `org.readera` | Remove nags, Background listening | `hxreborn/morphe-patches` |
| **Adobe Scan** | `com.adobe.scan.android` | Remove Ads and Tracking, Remove Attribution, Remove Login, Use System Font | `ihatenodejs/aidans-patches` |
| **1DM: Browser & Video Download** | `idm.internet.download.manager` | Remove ads and promotions, Remove 1DM+ promotions, Rename to IDM+ | `ginDoki19/GinArena-patch` & `lokesh-sparrow/loki-patches` |

### 🎬 Streaming & Video

| Application | Package | Key Patches | Source |
|-------------|---------|-------------|--------|
| **Prime Video** | `com.amazon.avod.thirdpartyclient` | Skip ads, Disable AI, Block analytics & tracking, Disable auto-updates, Hide device identifiers | `semicoloncolonel/mobile-morphe-patches` |
| **JioHotstar** | `in.startv.hotstar` | Premium unlock, Remove ads, Enable screenshots, Force HDR10, Bypass signature check, Enable screen mirroring, Disable notification permission prompt | `vippium/brokenn-patches` |
| **CapCut** | `com.lemon.lvoverseas` | Unlock Premium, Remove Watermark, Bypass Signature Check, Neutralize Play Billing, Block Telemetry & Trackers | `kveld9/kveld-extra-morphe-patches` |

### 📞 Communication

| Application | Package | Key Patches | Source |
|-------------|---------|-------------|--------|
| **Truecaller** | `com.truecaller` | Enable Premium, Disable ads, Disable telemetry, Disable update prompts, Disable call button haptics | `heval99/Heval-Morphe-Patches` |
| **Telegram** | `org.telegram.messenger` | Local Premium, Disable sponsored messages, Allow content saving, Enable saving stories, Hide seen/typing/story views/online status, Prevent secret media self-destruct, Boost download/upload speed, Hide app update prompts | Runtime Xposed |

---

## 🛠️ Building From Source

### Prerequisites

- JDK 21 (Temurin or OpenJDK)
- Android SDK with API 37 platform tools (configured via `ANDROID_HOME` or `local.properties`)

### Build Commands

```bash
# Clone the repository
git clone https://github.com/a092devs/NexFusion-Extras.git
cd NexFusion-Extras

# Run unit tests across all bundles
./gradlew testDebugUnitTest

# Assemble all .nxb release bundles
./gradlew assembleBundle

# Assemble the Extras bundle specifically
./gradlew :bundles:extras:assembleBundle
```

The compiled bundles will be generated in `bundles/extras/build/outputs/bundle/*.nxb`.

### Local Validation

Run the validation script to verify the build before manual testing:

```bash
# Linux/macOS
./scripts/validate-local.sh

# Windows PowerShell
./scripts/validate-local.ps1
```

---

## 🌐 Discovery & Release Pipeline

NexFusion discovers bundles through **patch sources**. The Extras source can be configured as:

- **GitHub Release Source:** Repository `a092devs/NexFusion-Extras` whose latest release provides compiled `*.nxb` assets.
- **Direct Feed Source:** A JSON endpoint declaring bundle versions, download URLs, and metadata.

Automated releases are published via [`.github/workflows/release.yml`](.github/workflows/release.yml) upon verified version declarations in `CHANGELOG.md`.

---

## 🤝 Contributing

Contributions, bug reports, and feature requests are welcome!

- **Feedback & Feature Requests:** Contact [@a092devs](https://t.me/a092devs) on Telegram.
- **Bug Reports & Pull Requests:** Ensure all unit tests pass prior to opening pull requests: `./gradlew testDebugUnitTest`
- All contributions must adhere to the runtime-only architecture (in-memory execution via LSPosed API 101/102, zero APK modification).
- Ensure target application stability by wrapping non-essential hooks in `runCatching` safeguards.

---

## 📜 Credits & Acknowledgments

NexFusion Extras is developed and maintained by **a092devs**. We gratefully acknowledge the open-source projects, reverse engineers, and library authors whose research and tools empower our patch ecosystem:

| Project | Contribution |
|---------|--------------|
| **[LSPosed](https://github.com/LSPosed/LSPosed)** | Core ART runtime hooking framework and official `libxposed` (API 101/102) |
| **[DexKit](https://luckypray.org/DexKit/en/)** | High-performance Dex bytecode pattern matching and opcode resolution |
| **[Morphe](https://morphe.software)** | Bytecode runtime hook patterns, fingerprint specifications, and shared utilities |
| **Upstream Morphe Patch Authors** | Individual patch implementations ported from various Morphe forks (see per-app sources above) |

---

## ⚠️ Disclaimer

This project is provided strictly for educational, research, and personal customization purposes. Modifying or hooking third-party applications at runtime may violate their Terms of Service and could result in unexpected behavior, account restrictions, or bans. **The author and contributors are not responsible or liable for any misuse, damage, data loss, or consequences resulting from the use of this software.** You use NexFusion Extras entirely at your own risk.

---

## ⚖️ License

NexFusion Extras is open-source software developed by **a092devs** and licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Third-party libraries, ported feature specifications, and upstream dependencies retain their respective licenses and attribution.