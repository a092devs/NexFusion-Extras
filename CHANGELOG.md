# Changelog

All notable changes to the NexFusion Extras patch bundle are documented here. Releases are dispatched
automatically on tag push (`*.*.*`) and via manual workflow dispatch. The section matching the release
tag becomes the release notes, falling back to generated commit notes when no section exists.

## 1.0.82

- **TikTok (`48.3.3`)**
  - Replaced legacy implementation with a new 9-patch modular suite inspired by `hik0w/TiktokPatchXposed` (`NexFusion settings menu`, `No ads & feed filters`, `Downloads & clean links`, `HD & original 4K upload`, `Playback & auto-scroll`, `Interface, AMOLED & theming`, `Comments & translation`, `Privacy & region spoof`, `Auto streaks & account tools`)
  - Fixed runtime startup and hook extra-storage compatibility with NexFusion
- **Chess.com (`4.10.40-googleplay`)**
  - Fixed hooks, unlimited puzzles prompt dismissal, bot unlock, and theme unlock
- **Telegram**
  - Fixed *Hide translate button* forcing translation when *Don't translate* is selected
- **WhatsApp**
  - Made *AMOLED black* and *Transparent system bars* standalone on the Default theme and unlocked Default theme options with auto-switch to Custom
- **Downloads**
  - Upgraded **Facebook**, **Instagram**, and **X/Twitter** downloads to highest/original quality
- **Targets**
  - Added **JioHotstar** `26.12.21.1`, **X** `12.54.4-prod.01`, **Instagram** `460.0.0.45.74`, and **TikTok** `48.3.3`

## 1.0.81

- **Chess.com**
  - Fixed Game Review interception, analysis crash, and Lichess overlay fallback
  - Fixed local premium unlock, added offline Lichess puzzles, and enabled Stockfish by default
  - Added **More → NexFusion Patches** settings menu, streamlined options, and polished popup styling

## 1.0.80

- **New App**
  - **Chess.com** (`4.10.40-googleplay`): Added 10 runtime patches ported from `Showshin/Showshin-Patches`:
    - **No ads** & **Disable `FLAG_SECURE`**
    - **Unlock Premium & Puzzles** (client-side Diamond tier)
    - **Unlock all bots** & **Unlock all themes**
    - **Unlimited Play Coach** & **Unlimited analysis** (Game Review)
    - **Stockfish engine** (with Lichess Cloud Eval fallback)
    - **Arrows in games** & **All-square coordinates**
- **Fixes & Docs**
  - **Facebook Lite**: Fixed Kotlin compilation issues from PR #35
  - Updated `README.md` with Facebook Lite and Chess.com

## 1.0.79

- **New App**
  - **Facebook Lite** (`544.0.0.11.106`): Added 10 runtime patches adapted from `facebook-lite-morphe`, including sponsored content/reels hiding, system font support, external browser links, video controls/downloads/auto-next, profile redirects, and launcher/in-app settings overlay
  - Contributed by [@Fexture69](https://github.com/Fexture69) ([PR #35](https://github.com/a092devs/NexFusion-Extras/pull/35))

## 1.0.78

- **entinyGram**
  - Added support for **entinyGram** using Telegram patches.

## 1.0.77

- **Instagram**
  - Fixed **Send keyboard GIFs** in DMs so GIFs picked from the keyboard enter the send flow properly instead of showing *"Tap the sticker icon to find and send GIFs."*

## 1.0.76

- **New App**
  - **Brave Browser**: Added 15 patches (all off by default), including AMOLED dark theme, external download manager, userscripts, and UI/privacy tweaks
- **Safety & Stability**
  - **Safe Mode & Crash Recovery**: Detects repeated startup crashes, auto-undoes the last changed toggle, saves a working snapshot, and shows a dynamically themed recovery popup
- **Improvements & Fixes**
  - **Play Store**: Extended **Hide Play Pass** to homepage promo banners
  - **Telegram**: Improved NexFusion menu detection in 3-dots and drawer layouts
  - **Instagram**: Added settings search, faster username copy, and updated ad blocking
  - **WhatsApp**: Fixed **Separate Groups** crash with 5+ tabs

## 1.0.75

- **Life360**
  - Add **Unlock Platinum** patch (`26.48.0`): unlocks Platinum membership UI, disables ads, suppresses trial/upsell CTAs, and clamps location request interval to 1s
  - Contributed by [@Fexture69](https://github.com/Fexture69) ([PR #34](https://github.com/a092devs/NexFusion-Extras/pull/34))

## 1.0.74

- **WhatsApp**
  - Fix the **Groups** tab icon not appearing in Default theme (visible across Default and all custom themes)
  - Disable navigation bar swipe and tap haptic vibration by default
  - Keep **Online** (green) and **Last seen** (yellow) colors consistent across all theme presets

## 1.0.73

- **Google Play Store**
  - Reduce unnecessary global `TextView.setText` and `View.setVisibility` hooks in Account Menu filtering for better stability and performance

## 1.0.72

- **WhatsApp**
  - Rebuilt **Theme Manager** with theme presets (iOS 27, MIUIX, Material Expressive, SkeuoUI, Custom), themed submenus, AMOLED black, transparent bars, custom colors, and JSON export/import
  - Added **Separate Groups & Chats**
  - Added **Chat Statistics**
  - Added **Remove Media Caption Limit**, **Transcode Unsupported Audio**, and **Mute Call Ringtone with Volume**
  - Added mode/source submenus for **Advanced Call Privacy** and **Call Recording**
  - Added per-contact incoming call blocking to **Per-contact custom privacy**

## 1.0.71

- **WhatsApp**
  - Fix **Jump to first message** to jump directly to the oldest message in the chat
  - Fix **Message read toast** detection and batch multiple simultaneous readers
  - Batch multiple simultaneous **Online** toast notifications into a single toast
  - Fix **Edit History** recording false edits on quoted replies or stamping the current time when viewing older messages, and include seconds in timestamps
- **Telegram**
  - Add the **Changes: ON / OFF** toggle to Edit History and include seconds in timestamps

## 1.0.70

- **Crunchyroll**
  - Fix **Auto-Skip Intro & Recap** to trigger reliably during playback
  - Fix double-tap forward/backward seeking leaving a full-screen touch-blocking overlay
  - Fix screen brightness jumping unexpectedly when opening the video player

## 1.0.69

- **Crunchyroll**
  - Add glowing double-tap skip overlay with unlimited multi-tap accumulation and hide center controls while seeking
  - Move Fullscreen/Landscape toggle to the bottom glass control bar and hide the duplicate top-right button
  - Add Remember Playback Speed and Fast Controls Auto-Hide with a themed delay sub-menu
  - Fix duplicate NexFusion settings popup on Home long-press

- **WhatsApp**
  - Fix status download targeting for the currently viewed status and bring the deleted status badge to the front
  - Fix message & status read toast notifications
  - Fix edit history diffing on quoted replies and remove forced 12-hour AM/PM time toggle

- **TikTok & TikTok Lite**
  - Migrate hooks to `SysAdminDoc/hushfeed` and add Circle to Search unblock

## 1.0.68

- **WhatsApp**: Added a set of new experimental features (online/status/message-read/status-deleted toasts, online dot indicator, status expiration timer, custom timestamps, double-tap to react, custom voice speed, HD voice notes, video note & cover photo downloaders, per-contact custom privacy, custom DPI, and more). Many of these are experimental and may not work on all WhatsApp versions yet — we will fix them as users report issues. Also added ban warnings on high-risk toggles, red deleted status/message icons, fixed the `"edited"` text false-positive, and enabled automatic alphabetical sorting in settings.

## 1.0.67

- **TDM (`2.2.4`)**: Added **Unlock Premium**, **Remove ads**, **Disable telemetry**, and **Strict TLS**.
- **Crunchyroll**: Added **Dub / Sub** availability indicators on episode thumbnails and Next Episode cards, fixed 3-button/2-button nav bar overlap, fixed floating navbar disappearing after returning to Home, and fixed scrolled episode styling and scrolling lag.
- **Google Play Store**: Fixed system back-gesture exit not closing the app.

## 1.0.66

- **Crunchyroll (`3.132.2`)**
  - Fixed **Skip animated splash** not skipping the startup splash video on newer Crunchyroll versions by handling the new `SplashVideoViewModel` startup flow in addition to `LegacyStartupActivity`.

## 1.0.65

- **Telegram**
  - Updated supported Play Store Telegram (`org.telegram.messenger`) target version to `13.4.6`.

## 1.0.64

- **Telegram**
  - Added support for **Nagram X Turbo** (`nu.gpu.nagramxturbo`).
- **Google Play Store**
  - Fixed a crash when switching accounts or swiping down (`UI_MODEL_RECEIVED` null emission guard).
  - Fixed a crash when opening Play Store links from external apps or browsers.
  - Improved AMOLED Black theme coverage across dark surfaces and drawables.

## 1.0.63

- **Telegram**
  - Fixed **Auto-reveal spoilers** so spoiler text spans and media spoilers are stripped and revealed reliably before messages render.
  - Improved **Boost download speed** with broader `FileLoadOperation` hooks, chunk-size tuning, and 4 GB Premium-safe part limits.
  - Improved **Boost upload speed** by removing the early `readBuffer` guard, lowering the chunk threshold, and raising concurrent request counts.
- **Google Play Store**
  - Preserved original UI and transition animations while keeping dark-mode AMOLED backgrounds active.

## 1.0.62

- **Battery Guru (`2.5.1.5+`)**
  - Updated ad blocking for the Next-Gen Google Mobile Ads SDK (`AdActivity`, `MobileAds` initialization, and ad unit checks).
  - Fixed the setup/permissions screen freezing and becoming unresponsive, and improved subscription state handling.
- **Google Play Store**
  - Fixed faint horizontal seam lines between rounded cards in the account menu.
  - Improved dark-surface handling across Material 3 containers, `View` backgrounds, `ColorDrawable`, and `GradientDrawable`.

## 1.0.61

- **Google Play Store**
  - Fixed account switching minimizing Play Store back to the home screen when the Games tab is hidden.
  - Fixed an account-switch crash while keeping the Home feed and Search results working normally.
  - Replaced the notification badge removal hook with a safer UI-based approach to improve stability on Play Store 55.x.
- **X (Twitter)**
  - Added support for X 12.54.3+ Compose timeline presenters so promoted posts inside threads and feeds are filtered properly.
  - Expanded ad filtering to catch sponsored posts, ad metadata, Grok upsells, Premium upsells, and subscribe prompts.
- **Facebook**
  - Fixed audio transcoding/muxing for Reels whose audio buffers needed chunked draining, preventing silent or missing audio on downloaded Reels.

## 1.0.60

- **Facebook**
  - Fixed Reel downloads playing with no audio by improving DASH manifest parsing and audio stream selection, clearing stale audio URLs between videos, and verifying audio tracks during muxing.
  - Automatically transcodes `xHE-AAC` audio tracks to standard **AAC-LC (128 kbps)** using Android's built-in `MediaCodec` so downloaded Reels play with sound across Android gallery and video players while keeping the video track untouched.

## 1.0.59

- **Telegram**
  - Added an **Edit history** toggle in NexFusion settings.
  - Moved the deleted message indicator inline next to the timestamp using a subtle, theme-matched trash icon instead of the red side badge.
- **WhatsApp**
  - Added **Copy without date & time** to strip date and time prefixes when copying multiple messages, with a **Sender name** submenu (`Keep` / `Remove`) to optionally strip sender names too.
- **Facebook**
  - Fixed duplicate and broken Reel downloads, and improved video/audio merging so saved Reels play properly with sound.

## 1.0.58

- **Facebook**
  - Fixed Reel downloads saving without original audio.
- **Telegram**
  - Fixed messages occasionally being falsely marked as deleted.
  - Fixed flickering and blinking of chat, group, and channel ID details on profile info pages.
- **Prime Video**
  - Added support for the latest Prime Video version and improved skipping of pre-roll intro ads.

## 1.0.57

- **Telegram**
  - Removed the extra quick-forward button shown next to messages when **Allow content saving** is enabled.
  - Fixed deleted messages flickering on and off in chats.

## 1.0.56

- **WhatsApp**
  - Added **In-app PDF preview** so you can view PDF documents directly inside WhatsApp, with an option to open them in an external app.
  - Improved **Message Scheduler** with a **Schedule message** option in the chat menu, contact picker, automatic sending, and the ability to view, edit, and delete scheduled messages.
- **Facebook**
  - Improved AI content filtering to also hide creator-labeled AI posts and reels.
- **Proton VPN**
  - Improved blocking of upgrade promotion pop-ups.

## 1.0.55

- **Telegram**
  - Fixed animation lag and row glitching when opening user, group, or channel profiles.
- **Crunchyroll**
  - Centered play/pause and forward/backward controls with modern PiP-style icons, updated bottom bar icons, and fixed swapped forward/backward actions.

## 1.0.54

- **Facebook**
  - Added initial patch support with an in-app **NexFusion settings** menu (long-press the Facebook logo at the top), including ad blocking (News Feed, Stories, Reels, Marketplace, affiliate links), feed filtering (suggested posts, People You May Know, Reels, Threads promos, AI content, stories), **Hide suggested stories**, **Hide Stories tray**, **Hide seen status** in stories, **Disable auto-refresh**, **AMOLED dark theme**, **Background playback**, **Disable HDR**, **Allow screenshots**, **Clean tracking URLs**, **Open links in external browser**, navigation tab hiding (Reels, Marketplace, Games), and media downloads (Posts/Watch 3-dot menu, Reels, and Stories saved to `Download/NexFusion/Facebook`).
- **Telegram**
  - Added **Show ID and DC in profile** (tap ID to copy) and **Show estimated registration date** on a separate row below the ID.
  - Added **Translate all chats** (automatic full-chat translation bar for non-Premium accounts) and improved **Always show Translate button** so non-Premium accounts can translate messages without hanging.
  - Added forwarding support for **text** messages and **media** (retaining original media types/extensions) in restricted chats and channels.
  - Fixed **user-initiated message deletion** when **Anti-delete messages** is enabled, removed duplicate **Disable double-tap reaction** entry, improved **Show message ID** alignment, and hardened hooks for **Hide phone number**, **Prevent secret media self-destruct**, **Disable screenshot notifications**, **Hide app update prompts**, and **Disable app logging**.
- **All Apps (NexFusion Settings) & X**
  - Sorted settings toggles alphabetically across all supported apps, fixed orientation handling for in-app settings dialogs, clarified in-app trigger instructions in patch descriptions, and updated X media download path to `Download/NexFusion/X`.

## 1.0.53

- **LinkedIn**
  - Unified all LinkedIn patches under a single **NexFusion settings** toggle in NexFusion Manager.
  - Added an in-app **NexFusion Settings** dialog accessible by long-pressing the **Home** bottom navigation tab, with search, grouped toggles, long-press option details, and quick app restart.

## 1.0.52

- **LinkedIn (`4.1.1288`)**
  - Added support for **LinkedIn `4.1.1288`**.
  - Fixed a white screen on launch caused by **Expand posts**.
  - Updated **Customize navigation bar** to properly hide the Video tab.
- **Truecaller (`26.49.9`)**
  - Added support for **Truecaller `26.49.9`**.
  - Added **Hide typing status** and **Private read receipts** patches.
- **Sofascore (`26.12.07`)**
  - Added support for **Sofascore `26.12.07`**.
  - Added **Hide inbox tips** patch.
- **Prime Video (`3.0.483.2247`, `3.0.484.2547`)**
  - Added support for **Prime Video `3.0.483.2247`** and **`3.0.484.2547`**.
  - Added **Auto-skip intro and recap** and **Skip Are you still watching** patches.

## 1.0.51

- **Discord (`359.24 - Stable`)**
  - Added compatibility for **Discord `359.24 - Stable`**.
  - Updated **Valenced** to **`1.4.3`** (includes Discord 357/358/359 support, `SliderProps` and bound constructor fixes, and UI/error boundary improvements).
  - Fixed **Check for updates** in Valenced Plugins settings failing with a "Failed to check for plugin updates" error.
- **Instagram (`460.0.0.45.74`)**
  - Added compatibility for **Instagram `460.0.0.45.74`**.
  - Fixed media download LiveTree extraction on `460.0.0.45.74`.
- **Google Play Store (`55.1.15-34`)**
  - Added compatibility for **Google Play Store `55.1.15-34 [0] [PR] 1047245551`**.

## 1.0.50

- **Google Play Store (`55.1.11-34`)**
  - Added **Hide app recommendations** to filter *You might also like*, *More apps to try*, *Featured stories*, and *Community posts* shelves in Play Store streams.

## 1.0.49

- **Instagram (`459.1.0.56.68`)**
  - Fixed internal debug options (`[INTERNAL] Pause Playback`, `Clear EQR cache`, `Show Reel Ranker Score`, etc.) appearing in Story menus when *Enable developer options* is enabled.

## 1.0.48

- **App Compatibility**
  - Added support for **Instagram `459.1.0.56.68`** and **NokoPrint `5.30.10`**.
- **Crunchyroll (`3.132.2`)**
  - Added **Liquid Glass Style** (Watch Screen cards, Show Page cards, Account/Profile styling, Skip buttons, Floating Navigation Bar, and Glass Player UI) — all Crunchyroll options start disabled by default so you can enable what you want in NexFusion settings.
  - Added **Floating Liquid Glass Navigation Bar** on the home screen with Home long-press to open NexFusion settings and Account long-press support.
  - Added **Glass Player** bottom control bar (`Lock`, `-10s`, `Play/Pause`, `+10s`, `Speed`, `Aspect`, `Subtitles`) positioned cleanly below the seekbar, syncing with player auto-hide and staying hidden in Picture-in-Picture mode.
  - Added a **dynamic Aspect Ratio icon** that updates across `Fit`, `Fill`, `100%`, `Stretch`, and `Zoom`.
  - Added **Subtitle Drag & Pinch Resize** and **Browse Default Sort: Newly Added**.
  - Improved **Hide feed & show promos** to also hide `Trending Anime` and `Most Popular` promotional rows.
  - Added **Rounded Posters** option.

## 1.0.47

- Signed release bundles consistently with the official release key so future updates verify without certificate mismatches.

## 1.0.46

- **X (Twitter)**
  - Unified X patches into a single **NexFusion settings** menu inside the app (long-press the top-left profile icon) with search, feed/timeline filters, download options, and layout customization.
- **Crunchyroll**
  - Unified Crunchyroll options into **NexFusion settings** inside the app (long-press the Home button).
  - Added player toolbar **Speed**, **Aspect Ratio**, **Subtitle**, **Lock**, and **PiP** controls, swipe gestures for brightness and volume, and fixed Picture-in-Picture **Play/Pause**, **Rewind 10s**, and **Forward 10s** actions.
- **WhatsApp**
  - Added range-based streaming for large audio and video media previews with docked seekbar and playback controls, rounded preview windows, and full-screen support.

## 1.0.45

- **WhatsApp**
  - Fixed Media Preview errors when previewing media from messages using newer CDN paths or expired URLs.

## 1.0.44

- **Telegram**
  - Fixed the **NexFusion** option alignment in the three-dots menu so both the icon and text line up properly across screen sizes and Telegram clients.
  - Deleted messages now dim immediately in real time while a chat is open, display a delete badge icon, and can still be deleted manually by you.
  - Improved **Hide Stories**, **Hide Sponsored Ads**, **Allow Content Saving**, and **Local Premium** on newer Telegram builds.
  - Added **Mark read after send**, **Unlimited pinned chats**, **Disable double-tap reaction**, **Disable number rounding**, **Auto-reveal spoilers**, **Show message ID**, **Disable app logging**, **Fix TL scheme parse errors**, and **Disable channel / profile swipe back**.
- **Crunchyroll**
  - Fixed Picture-in-Picture (PiP) playback controls (**Play/Pause**, **Rewind 10s**, **Forward 10s**) with cleaner solid icons and proper Play/Pause icon updates.

## 1.0.43

- **Telegram**
  - Fixed anti-delete so deleted messages and media stay visible and dimmed even after sending new messages in the same chat.
  - Moved NexFusion settings to the three-dots menu instead of a floating pill.
  - Added options to hide stories, hide proxy sponsor messages, allow unlimited pinned chats, and disable double-tap reactions.
  - Added support for Nagram X (`13.4.6-7ef6131`), ForkClient Beta (`13.4.7.0`), and Forkgram Classic (`13.3.1.0`).
- **WhatsApp**
  - Improved hiding Meta AI buttons.
  - Removed the Groups tab and tab sorting options to prevent crashes.
- **Instagram**
  - Updated the NexFusion settings popup to match WhatsApp and Telegram, including a Restart Instagram button.

## 1.0.42

- **WhatsApp**
  - Added a **Default** theme style preset to disable the floating bar and restore WhatsApp's native colors.
  - Stopped style presets (`iOS Liquid`, `MIUIX`, `Material`, `Monet`) from overriding your accent or chat bubble colors.
  - Kept emoji timestamp pills consistent with your **Sent bubble** color (or native WhatsApp colors when left at default), and added a **Default WhatsApp bubbles** reset option.

## 1.0.41

- **WhatsApp**
  - Improved custom theme color mapping to preserve dark surface luminance and foreground text contrast when an accent color is active.

## 1.0.40

- **Instagram**
  - Fixed **NexFusion • Instagram Settings** option titles collapsing to zero width inside vertical cards, making all Quick Actions and Active Patch Toggles readable again.
  - Enabled Instagram patch toggles by default when active in NexFusion Manager so features work immediately without manually flipping every in-app toggle first.

## 1.0.39

- **WhatsApp**
  - Added compatibility for WhatsApp `2.26.49.97`.
- **Discord**
  - Added compatibility for Discord `359.20 - Stable`.
- **Cleanup**
  - Removed 13 unused internal declarations and fingerprints across Crunchyroll and Instagram.

## 1.0.38

- **WhatsApp**
  - **In-app NexFusion Settings & Theme Redesign**:
    - Redesigned **NexFusion Settings** inside WhatsApp with alphabetical sorting, app-native theming, dynamic screen-aware sizing, long-press details, radio submenus (deleted-message indicator style and custom DPI scaling), Known AB Props browser, Auto-Reply / Auto-Mute configuration, and a Message Scheduler (up to 30 days).
    - Simplified the **Themes** tab with app-native palettes, a **Monet** preset, live navigation bar updates, and frosted translucent backdrop blur for the floating navigation bar.
    - All toggles inside WhatsApp work independently from NexFusion Manager selections.
  - **New Privacy & Utility Patches**:
    - Added DND Mode, Always Online, Bypass Screenshot Restriction, Hide Archived Chats, Locked Chats Privacy, Presence Indicators, Jump to First Message, Sticker Send Confirmation, Preserve Deleted-for-Me Messages, Disable Proximity Sensor, Voice Note Transcription, AB Props Override, Parallel Downloads, Copy Status Text, Text Status Composer, Call Recording, Advanced Call Privacy, Hide Extra Home Tabs, Floating Navigation Bar, Bubble Colors, Custom DPI & Time, Hide Meta AI, Auto-Mute Unknown Senders, Batch Export Media, and Quick Auto-Reply.
- **Instagram & Telegram**
  - Updated in-app **NexFusion Settings** with dynamic screen-aware sizing, app-native theming, and a top long-press hint banner, with all toggles working independently from NexFusion Manager.

## 1.0.37

- **Google Play Store**
  - Updated **Google Play Store** compatibility and account menu filtering.
- **Crunchyroll**
  - Enabled **Disable telemetry** and updated supported version compatibility.
- **Compatibility**
  - Updated supported app targets for **Adobe Scan** and **WhatsApp**.

## 1.0.36

- **X (Twitter)**
  - Switched X patches to use **crimera/piko** as the upstream source and added new features and customization options:
    - **Feed & Timeline**: Hide new posts pill, Hide compose button, Hide FAB menu buttons, Hide Discover more, Hide Videos for you, Hide who to follow, Hide Spaces bar, Hide timeline tabs bar, Hide post dividers, and Hide AI-generated posts.
    - **Features & UI**: Enable quality-of-life features, Show poll results without voting, Unlock color customization, Disable blur, Disable Chirp font, Restore legacy follower lists, Enable PiP mode automatically, Enable Undo Posts, Default media tab to Photos, Sort replies by recent, and Hide post author actions.

## 1.0.35

- **APKMirror Installer**
  - Added support for **APKMirror Installer** with ads disabled and Pro features unlocked.
- **Battery Guru**
  - Added support for **Battery Guru** with ads disabled and Pro features unlocked.
- **Heart Rate Monitor**
  - Added support for **Heart Rate Monitor** to remove ads and skip the slow startup splash screen.
- **Compatibility**
  - Updated supported app targets for **Crunchyroll**, **WhatsApp Business**, and Telegram clients.

## 1.0.34

- **Alarmy**
  - Added support for **Alarmy** (`26.42.0`, `26.44.3`) with the **Unlock Premium** patch.
- **MacroDroid**
  - Added support for **MacroDroid** (`6.2.9`, `6.3.6`) with the **Unlock Pro** patch.

## 1.0.33

- **General**
  - Added recommended and supported target versions across supported Extras apps.
- **Instagram**
  - Fixed a startup freeze/ANR in **Download media** caused by slow story menu method scanning.

## 1.0.32

- **Google Play Store**
  - Fixed an issue where opening external Play Store links (from browsers or other apps) could sometimes land on the Play Store homepage instead of the target app's details page.

## 1.0.31

- **Google Play Store**
  - Added **Hide Shop devices** to remove the Shop devices entry from the account menu.
  - Added **Hide Play Points** to hide the Play Points card and tier status from the account menu.
  - Added **Hide Offers tab** to hide the Offers tab from the bottom navigation bar.
  - Added **Open on Games tab**, **Open on Apps tab**, **Open on Books tab**, and **Open on You tab** start-screen options.

## 1.0.30

- **Prime Video**
  - Added **Enable screenshots** patch to allow screenshots and screen recordings during playback.
  - Fixed forward seeking bouncing back near ad markers and improved ad-skipping reliability in **Skip ads**.
  - Fixed a missing hook in **Disable AI**.
- **Truecaller**
  - Fixed **Enable Premium** detection (Gold tier, active status, feature unlocks) and hid the redundant Premium tab.
  - Improved **Disable ads** across placements.
  - Added **Hide after-call screen**, **Anonymous profile viewing**, and **Stop contact upload** patches.

## 1.0.29

- **Prime Video**
  - **Skip ads**: Fixed a crash when preparing the ad plan and updated the patch to automatically skip server-inserted ad breaks instead of leaving them playable inside the video.

## 1.0.28

- **Google Play Store**
  - Fixed a synchronization issue where enabling **Minimal search home** alongside **Hide Games tab**, **Hide Apps tab**, **Hide Books tab**, or **Hide You tab** (or combining multiple Account menu / Manage apps & device toggles) caused later toggles to be ignored. All selected Play Store options now apply together regardless of toggle order.

## 1.0.27

- **Google Play Store**
  - Added support for **Google Play Store** (`com.android.vending`).
  - **Ad & Promotion Blocking:** Hide sponsored app cards, ad clusters, promoted search suggestions, spotlight headers, editorial promotions, pre-registration games, and promoted search shelves.
  - **Sort Search Results:** Added a **Sort** chip on phone search results with **Most downloaded** and **Highest rated** options.
  - **Account Menu & Manage Apps:** Added individual toggles to hide notification badge, Help & feedback, Personalization, Play Points reminder, Notifications & offers, Payments & subscriptions, experimental features, Library, Play Pass, Play Protect, device sync, Ratings & reviews, and Contributions.
  - **Navigation, Updates & Theme:** Added Minimal search home, individual toggles to hide Games/Apps/Books/You tabs, Block self-updates, and **AMOLED theme**.
- **Amazon Prime Video**
  - Fixed **Skip ads** fallback when `EmptyAdPlan.INSTANCE` is unavailable or differently structured.

## 1.0.26

- **Screenshots & Screen Recording**
  - Fixed black-screen screenshots during protected video playback in **Crunchyroll** and **JioHotstar**.
  - Updated screenshot and screen-recording bypass support across **Crunchyroll**, **JioHotstar**, **Instagram**, **Telegram** (and supported clients), and **TikTok**.
- **Crunchyroll**
  - Added **Keep downloads alive on screen off** so offline downloads continue reliably when the screen turns off.
  - Fixed **Hide Cast** and **Disable background services** compatibility on newer Crunchyroll versions.
- **NokoPrint**
  - Fixed **Block Ads**, **Block Trackers**, **Remove Extra Files**, **Printer-Compatible Connections**, and **Skip Welcome Screen** on newer NokoPrint versions.

## 1.0.25

- **New App Support**
  - Added support for **SofaScore** (ad-free experience, unlocked VIP/Pro features, and custom layout/feed options).
- **Restored Apps**
  - Brought back support for **Amazon Prime Video**, **JioHotstar**, and **Telegram** (along with supported Telegram clients).
- **Instagram**
  - Fixed media downloading (including carousels and poster usernames) on newer Instagram builds.
  - Fixed the option to remove the extra space under the bottom navigation bar.

## 1.0.24

- **WhatsApp**
  - Fixed message key detection and startup reliability so patches initialize cleanly without repeated errors.
  - Added support for **WhatsApp Business**.
- **Removed Apps**
  - Dropped support for **Telegram** (and Telegram clients), **Amazon Prime Video**, and **JioHotstar**.

## 1.0.23

- **Instagram**
  - Fixed the download option missing from post and reel menus and fixed media detection on newer Instagram versions.
  - Updated the menu icon to indicate multiple download actions.
- **WhatsApp**
  - Updated anti-revoke message and status detection and improved compatibility for showing last seen and online status on newer WhatsApp versions.

## 1.0.22

- **Discord**
  - Switched from Revenge to **Valenced** so newer Discord versions are supported, including live plugin installation, **Themes**, and plugin repositories.
- **WhatsApp**
  - Added a new **Bar height** option so you can customize how tall the floating bottom bar is.
  - Fixed a crash on startup and improved the floating bar layout so it adjusts cleanly across portrait and landscape screens.
- **Telegram**
  - Improved the **NexFusion** settings menu so it appears reliably in the three-dots menu across official Telegram and supported Telegram clients, with proper icon visibility in both light and dark themes.
- **TikTok**
  - Fixed issues with **Show Author Region**, **Exact Counts**, and **Seekbar** breaking the app.
- **Media Downloads (Instagram, Pinterest, LinkedIn, TikTok)**
  - Cleaned up and standardized saved file names across supported apps.

## 1.0.21

- **LinkedIn**
  - Fixed **Copy text** so long-pressing a post's text copies the full post, including text behind `...more`.
  - Fixed **Save document as PDF** to properly read multi-page document slices and save single-slice or multi-slice documents as a PDF.
  - Fixed **Download media** so the download button only appears inside full-screen photo, video, profile picture/banner, and document viewers instead of showing a stray button on the feed.
  - Removed the non-clickable **Post menu items** (`⋯` menu extension) option.
  - Cleaned up messaging privacy option names (**Hide typing indicator** and **No read receipts**).
- **CapCut**
  - Dropped **CapCut** support from the Extras bundle.

## 1.0.20

- **Pinterest**
  - Fixed video downloads saving as 0 bytes or falling back to `.jpg` images by streaming directly via `HttpURLConnection` + `MediaStore` (with HLS `.m3u8` support), filtering out `.mpd`/thumbnail false matches, and scanning obfuscated video model objects.
- **CapCut**
  - Added **Unlock Ultra HD / 4K / 60fps Export**, **Unlock Premium Templates**, **Bypass Geo-Block**, **Bypass Effects Region Restriction**, **Bypass Unsafe App Modal**, and **VPN & Proxy Compatibility**.
  - Enhanced **Unlock Premium**, **Bypass Signature Check**, and **Neutralize Play Billing** with additional entitlement, PGL SSDK/CrackingInterceptor/Painter SDK, and Google Billing hooks.

## 1.0.19

- **Telegram & Clients**
  - Fixed the **NexFusion** option in the top-right 3-dots menu on both the home screen and topic groups across newer and older Telegram clients.
  - Renamed the entry to **NexFusion** and added an aligned menu icon matching native spacing.

## 1.0.18

- **Telegram & Clients**
  - Moved **NexFusion Settings** into the top-right 3-dots overflow menu on home and topic screens so it is available immediately without overlapping toolbar icons.

## 1.0.17

- **TikTok Lite, LinkedIn & Pinterest:** Included fixes for TikTok Lite force-close issues, LinkedIn copy text / save document as PDF, and Pinterest videos saving with a `.jpg` extension instead of video.
- **Removed Apps:** Dropped **Facebook** and **Messenger** patches from the Extras bundle.

## 1.0.16

- **Facebook** *(New)*: Added ad and sponsored content blocking, feed cleanups, media & story downloads, story and chat privacy controls, link sanitization, AMOLED black theme, and a single-page **NexFusion Settings** menu (long-press the Facebook logo, Menu, Home, or Profile tab).
- **Messenger** *(New)*: Added privacy controls, story & voice message saving, anti-unsend, screenshot restriction bypass, chat head video fix, original quality photos, Meta AI & UI decluttering, and AMOLED dark theme.
- **Pydroid 3** *(New)*: Added Premium unlock, tracking blocker, and AMOLED dark theme.
- **X (Twitter):** Improved **Hide Grok** (removes the Grok tab and post buttons) and updated **Unlock Video Downloads** for newer builds.
- **Telegram:** Improved sponsored message blocking across all supported clients.
- **Universal Compatibility:** Removed pinned app target versions so patches apply dynamically across stable updates.

## 1.0.15

- **Adobe Scan:** Fixed the startup crash, added **Unlock Premium** to unlock premium features and PDF tools, and improved ad and tracking blocking stability.

## 1.0.14

- **Pinterest:** Fixed crash when opening pins or photos with image/video downloading enabled.
- **WhatsApp:** Fixed View Once with unlimited View Once enabled so the sender is still notified, and prevented Blue Ticks on Reply from marking chat messages as read when opening View Once or playing media.

## 1.0.13

- **X:** Fixed hook compatibility on the latest X update.
- **Telegram:** Restored patch logging output.

## 1.0.12

- **Pinterest** *(New)*: Added support for downloading highest-quality images and videos, removing sponsored pins and ad views, sanitizing shared and copied links, neutralizing advertising ID, disabling AppsFlyer tracking, dismissing email confirmation dialogs, hiding comments, and hiding search history.
- **WhatsApp**: Removed DND Mode to resolve message sending delays and failures, and fixed NexFusion settings menu visibility, Hide read receipts, Hide played receipts, and Disable view once.
- **X (Twitter)**: Updated ad removal, video download unlocking, premium upsell removal, update screen blocking, DM call hiding, search suggestion pausing, sensitive media, video auto-scroll, timeline auto-refresh, and Grok hiding for X `12.48.1`.

## 1.0.11

- **WhatsApp**: Fixed blue ticks on emoji reactions and voice notes, scaled frosted theme blur with opacity, and clarified DND mode offline behavior.
- **Instagram**: Fixed anonymous story viewing.
- **Proton VPN**: Fixed connection issues and updated promotion hiding for `5.22.3.0`.
- **Telegram**: Fixed settings description wording.

## 1.0.10

- **WhatsApp**
  * Fixed **Blue ticks on reply** on newer WhatsApp versions.
  * Removed the non-working *Block status & updates ads* option from NexFusion and in-app settings.

## 1.0.09

- **WhatsApp**
  * Added an iOS-style Liquid Glass floating navigation bar with smooth tap/drag tab switching, uniform pill sizing, and a swipe vibration toggle.
  * Added **iOS Liquid**, **MIUIX**, and **Material** theme presets, improved AMOLED dark and chat bubble coloring, and added customizable bar padding, icon/text sizes, and tab colors.

## 1.0.08

- **WhatsApp**
  * Added custom theming inside NexFusion settings (colors, chat screen, AMOLED black, customizable floating glass nav bar, and theme import/export).
- **Telegram**
  * Added support for 22 more Telegram clients, an in-app NexFusion settings menu, better Local Premium support, anti-disappearing messages/media, screenshot notification blocking, and faded display for deleted messages.
- **X (Twitter)**
  * Improved share-link cleaning/rewriting, search suggestion pausing, and video download compatibility.

## 1.0.07

- **WhatsApp**
  * **Anti-revoke messages & statuses**: Fixed the deleted (`🚫`) indicator not appearing on deleted messages and statuses.
  * **Show last seen & online**: Fixed last seen and online status taking too long to appear on top chats or only showing after scrolling.

## 1.0.06

- **Telegram:**
  * Updated **Allow content saving** for newer Telegram versions (`13.4+`).
  * Added **Enable news feed**.
- **Instagram & WhatsApp:**
  * Updated NexFusion settings and helper dialogs to size dynamically based on each device's usable screen dimensions and orientation instead of fixed sizes.

## 1.0.05

- **WhatsApp:**
  * Added **Add audio to sticker** to enable adding sound effects, voice recordings, and audio files when creating stickers.
  * Added a search bar at the top of **NexFusion** settings to quickly filter toggles.
  * Fixed **Show last seen & online** so status no longer appears on group or channel rows and only shows for contacts who have made their status visible.

## 1.0.04

- **App Roster:**
  * Added **Discord**, **LinkedIn**, **Crunchyroll**, **Instagram**, **Proton VPN**, **1.1.1.1**, and **X** (18 supported apps total).
  * Updated README with supported app count.
- **Instagram:**
  * Added scrollable, alphabetically sorted **NexFusion • Instagram Settings** (long-press **Home** tab) with quick actions and real on/off switches for all active patches.
  * Added **Enable developer options** (long-press **Search** tab to open Developer Options directly without crashing).
  * Added **Ask before refresh** with a uniform NexFusion **Confirm refresh** dialog (`Cancel` / `Refresh`).
  * Added **Rounded post corners**, **Upload Instants from gallery**, **Fake location**, **Copy profile username**, **Always show full captions**, **Disable swipe to camera**, **Hide Notes tray**, **Disable repost button**, **Hide community notes**, **Remove space under tab bar**, and **Reels auto-scroll**.
  * Expanded **Hide Meta AI** to cover Meta AI layouts, prompts, search cards, and search bar hints.
  * Fixed **Direct chat bubbles** for Android 10+ by enabling channel bubbles and publishing long-lived conversation shortcuts.
  * Merged duplicate patches (**Hide ads** and **Allow screenshots**) for a cleaner patch list.
- **Crunchyroll:**
  * Removed non-working patches for a cleaner, more reliable experience.

## 1.0.03

- **WhatsApp:**
  * Added **Keep status on screen** to prevent statuses from auto-advancing until you tap or swipe.
  * Added **Expand long messages** to automatically expand truncated messages without tapping *Read more*.
  * Added **Hide played receipts** to prevent sending played receipts when listening to voice notes.
  * Added **Blue ticks on reply** to keep read receipts hidden until you reply in that chat.
  * Fixed **Download status** and shared media downloads to save via `MediaStore.Downloads` on Android 10+, target the currently active status page, and resolve video, image, and audio media files reliably.
  * Improved **Anti-revoke messages & statuses** with revoked indicators on deleted messages and statuses.
  * Updated the **Edit history** dialog to match NexFusion's UI.
  * Improved **Hide channels** and **Block status & updates ads** filtering in Updates and Status.
  * Restricted **Media preview** to images and videos only (removed from voice notes).
  * Fixed **NexFusion Settings** dialog sizing and padding inside WhatsApp.

## 1.0.02

- **WhatsApp:**
  * Fixed **Edit history** not initializing on the first chat opened after restarting WhatsApp.
  * Added **Hide channels** to remove channel recommendations and sections from the Updates tab.
  * Added **Block status & updates ads** to hide sponsored ads in Status and Updates.

## 1.0.01

- **WhatsApp:**
  * Added **NexFusion settings** inside WhatsApp to toggle patches and restart directly from the app.
  * Added privacy patches: **Ghost mode**, **Freeze last seen**, **Hide typing & recording**, **Hide read receipts**, **Hide status view**, **Hide delivered ticks**, **Disable view once**, **Anti-disappearing messages**, **Block incoming calls**, and **DND mode**.
  * Added media & download patches: **Download view once**, **Download status**, **Download profile photo**, **HD media quality**, and **Media preview**.
  * Added chat & general patches: **Anti-revoke messages**, **Anti-revoke statuses**, **Show edited message history**, **Delete for everyone anytime**, **Hide forwarded tag**, **Remove forward limit**, **Unlimited pinned chats**, **Show last seen and online**, and **Translate chat & messages**.
  * Added **Anti-ban & bootloader spoofer** and **Spoof Play Store installer** (*use at your own risk — modifying app behavior may lead to an account ban*).

## 1.0.00

- **Initial Release:**
  * Launched **NexFusion Extras** (`1.0.00`) with **Dynamic** version matching and full **English** & **简体中文 (Chinese)** localization for all 51 patches across 10 applications.
- **Telegram:**
  * Added **Local Premium**, **Disable sponsored messages**, **Allow content saving**, and **Enable saving stories**.
  * Added Ghost Mode patches: **Hide seen status**, **Hide typing status**, **Hide story views**, **Hide online status**, and **Prevent secret media self-destruct**.
  * Added **Boost download speed**, **Boost upload speed**, and **Hide app update prompts**.
- **1DM: Browser & Video Download:**
  * Added **Remove ads and promotions** (including Appodeal SDK blocking), **Remove 1DM+ promotions** (hides the Install 1DM+ banner, Shoppers Search button, offer strip, and upgrade row), and **Rename to IDM+**.
- **Adobe Scan:**
  * Added **Remove Ads and Tracking** (blocks InMobi, Adobe Growth/AJO, Facebook SDK, Firebase Performance, and Crashlytics), **Remove Attribution**, **Remove Login**, and **Use System Font**.
- **JioHotstar:**
  * Added **Premium unlock**, **Remove ads**, **Enable screenshots**, **Force HDR10**, **Bypass signature check**, **Enable screen mirroring**, and **Disable notification permission prompt**.
- **CapCut:**
  * Added **Unlock Premium**, **Remove Watermark**, **Bypass Signature Check**, **Neutralize Play Billing**, and **Block Telemetry & Trackers**.
- **Prime Video:**
  * Added **Skip ads**, **Disable AI**, **Block analytics & tracking**, **Disable auto-updates**, and **Hide device identifiers**.
- **Truecaller:**
  * Added **Enable Premium**, **Disable ads**, **Disable telemetry**, **Disable update prompts**, and **Disable call button haptics**.
- **WPS Office, NokoPrint & ReadEra:**
  * **WPS Office:** Added **Unlock Premium & VIP** and **MicroG Auth & Play Services Bypass**.
  * **NokoPrint:** Added **Block Ads**, **Block Trackers**, **Remove Extra Files**, **Remove Extra Stores**, **Stop Background Sync**, **Printer-Compatible Connections**, and **Skip Welcome Screen**.
  * **ReadEra:** Added **Remove nags** and **Background listening**.
