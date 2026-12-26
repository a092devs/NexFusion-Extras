// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore

import android.app.Application
import android.os.Build
import android.widget.Toast
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.extras.playstore.discovery.DexKitResolver
import io.github.a092devs.nexfusion.extras.playstore.discovery.HookGroup
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import io.github.a092devs.nexfusion.extras.playstore.discovery.TargetCache
import io.github.a092devs.nexfusion.extras.playstore.full.FullRemovalPolicy
import io.github.a092devs.nexfusion.extras.playstore.full.ItemStatsIndex
import io.github.a092devs.nexfusion.extras.playstore.full.ItemStatsStore
import io.github.a092devs.nexfusion.extras.playstore.full.OptionalDexKitResolver
import io.github.a092devs.nexfusion.extras.playstore.full.OptionalGroup
import io.github.a092devs.nexfusion.extras.playstore.full.OptionalTargetCache
import io.github.a092devs.nexfusion.extras.playstore.full.OptionalTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchOrder
import io.github.a092devs.nexfusion.extras.playstore.full.SearchResultOrdering
import io.github.a092devs.nexfusion.extras.playstore.full.SearchScopeState
import io.github.a092devs.nexfusion.extras.playstore.full.SearchSortState
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamOwners
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamRefresh
import io.github.a092devs.nexfusion.extras.playstore.full.SearchVisibility
import io.github.a092devs.nexfusion.extras.playstore.hook.AccountMenuFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.AmoledThemeFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.ItemStatsRecorder
import io.github.a092devs.nexfusion.extras.playstore.hook.ManageAppsFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.PersistentNavFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.PresentationClassifier
import io.github.a092devs.nexfusion.extras.playstore.hook.ProtoEditor
import io.github.a092devs.nexfusion.extras.playstore.hook.RemovalPolicy
import io.github.a092devs.nexfusion.extras.playstore.hook.SearchRootFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.SearchSortFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.SearchSortInstallation
import io.github.a092devs.nexfusion.extras.playstore.hook.SearchSuggestionFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.SelfUpdateFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.SpotlightHeaderFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.StreamCacheFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.StreamNodeFilter
import io.github.a092devs.nexfusion.extras.playstore.hook.StreamResponseFilter
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSettings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSwitch
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.MinimumRatings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.SearchSortAvailability
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.StartTab
import io.github.a092devs.nexfusion.patch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private object PlayStoreRuntime {
    val enabledSwitches = mutableSetOf<FilterSwitch>()
    var hideAdsEnabled: Boolean = false
    var startTab: StartTab = StartTab.UNCHANGED

    private val streamHooksInstalled = AtomicBoolean(false)
    private val navHooksInstalled = AtomicBoolean(false)
    private val manageAppsHooksInstalled = AtomicBoolean(false)
    private val selfUpdateHooksInstalled = AtomicBoolean(false)
    private val accountMenuHooksInstalled = AtomicBoolean(false)
    private val searchSortHooksInstalled = AtomicBoolean(false)
    private val amoledHooksInstalled = AtomicBoolean(false)

    private var cachedCoreTargets: Pair<TargetCache.Key, ResolvedTargets.Resolved>? = null
    private var cachedOptionalTargets: OptionalTargets? = null
    private var activeGraphPolicy: DynamicRemovalPolicy? = null
    private var graphHookInstalled: Boolean = false

    fun cacheKey(appContext: Application): TargetCache.Key {
        val packageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
        return TargetCache.Key(
            targetVersionCode = versionCode,
            targetLastUpdateTime = packageInfo.lastUpdateTime,
            moduleVersionCode = 1L,
            moduleApkPath = "nexfusion-extras",
        )
    }

    fun apkPaths(appContext: Application): List<String> = buildList {
        val appInfo = appContext.applicationInfo
        add(appInfo.sourceDir)
        appInfo.splitSourceDirs?.let(::addAll)
    }

    @Synchronized
    fun resolveCoreTargets(appContext: Application): Pair<TargetCache.Key, ResolvedTargets.Resolved>? {
        cachedCoreTargets?.let { return it }
        val key = cacheKey(appContext)
        val dataDir = appContext.applicationInfo.dataDir
        val resolved = TargetCache.load(dataDir, key) ?: DexKitResolver.resolve(apkPaths(appContext)).also {
            TargetCache.store(dataDir, key, it)
        }
        return when (resolved) {
            is ResolvedTargets.Missing -> {
                PatcherLog.error { "PlayStore: core targets unresolved (${resolved.reason})" }
                null
            }
            is ResolvedTargets.Resolved -> {
                val pair = key to resolved
                cachedCoreTargets = pair
                pair
            }
        }
    }

    @Synchronized
    fun resolveOptionalTargets(appContext: Application, groups: Set<OptionalGroup>): OptionalTargets? {
        val existing = cachedOptionalTargets
        if (existing != null && groups.all { existing.hasTargets(it) }) return existing
        val key = cacheKey(appContext)
        val dataDir = appContext.applicationInfo.dataDir
        val resolved = OptionalTargetCache.load(dataDir, key, groups)
            ?: OptionalDexKitResolver.resolve(apkPaths(appContext), groups).also { next ->
                val merged = existing?.withMoreCompleteGroups(next) ?: next
                OptionalTargetCache.store(dataDir, key, merged)
            }
        cachedOptionalTargets = existing?.withMoreCompleteGroups(resolved) ?: resolved
        return cachedOptionalTargets
    }

    fun currentSettings(): FilterSettings = FilterSettings(
        enabled = enabledSwitches.toSet(),
        startTab = startTab,
    )

    fun ensureStreamHooks(appContext: Application, classLoader: ClassLoader, installSearchExtras: Boolean) {
        val (_, targets) = resolveCoreTargets(appContext) ?: return
        if (!streamHooksInstalled.compareAndSet(false, true)) return

        val mismatches = HookGroup.inputMismatches(targets)
        val sponsored = PresentationClassifier.from(classLoader, targets)
        val policy = DynamicRemovalPolicy(sponsored, classLoader, targets)
        activeGraphPolicy = policy

        fun tryInstall(group: HookGroup, block: () -> Unit): Boolean {
            val reasons = mismatches[group]
            if (reasons != null) {
                PatcherLog.error { "PlayStore: hook group '${group.label}' refused: ${reasons.joinToString("; ")}" }
                return false
            }
            return runCatching { block() }
                .onFailure { PatcherLog.error(it) { "PlayStore: hook group '${group.label}' failed" } }
                .isSuccess
        }

        graphHookInstalled = tryInstall(HookGroup.GRAPH) {
            StreamNodeFilter.install(classLoader, targets, policy)
        }
        tryInstall(HookGroup.CACHE) {
            StreamCacheFilter.install(classLoader, targets, policy)
        }
        tryInstall(HookGroup.RESPONSE) {
            StreamResponseFilter.install(classLoader, targets, policy)
        }
        if (installSearchExtras) {
            targets.suggestion?.let { suggestion ->
                tryInstall(HookGroup.SEARCH) {
                    SearchSuggestionFilter.install(classLoader, suggestion)
                }
            }
            targets.spotlight?.let { spotlight ->
                tryInstall(HookGroup.SPOTLIGHT) {
                    SpotlightHeaderFilter.install(classLoader, targets, spotlight)
                }
            }
        }
    }

    fun ensureSearchSortHooks(appContext: Application, classLoader: ClassLoader) {
        if (!SearchSortAvailability.supports(appContext.resources.configuration.smallestScreenWidthDp)) {
            PatcherLog.info { "PlayStore: search sort skipped on tablet" }
            return
        }
        ensureStreamHooks(appContext, classLoader, installSearchExtras = true)
        if (!searchSortHooksInstalled.compareAndSet(false, true)) return
        val (_, targets) = resolveCoreTargets(appContext) ?: return
        val policy = activeGraphPolicy ?: return
        if (!graphHookInstalled) return

        val groups = setOf(
            OptionalGroup.SEARCH_ORDER,
            OptionalGroup.SEARCH_ROOT,
            OptionalGroup.SEARCH_SORT_CHIP,
        )
        val optionalTargets = resolveOptionalTargets(appContext, groups) ?: return
        if (optionalTargets.searchOrder == null || optionalTargets.searchRoot == null || optionalTargets.searchSortChip == null) {
            PatcherLog.info { "PlayStore: search sort targets unresolved (${optionalTargets.failures})" }
            return
        }
        val stats = requireNotNull(optionalTargets.searchOrder)
        val root = requireNotNull(optionalTargets.searchRoot)
        val chip = requireNotNull(optionalTargets.searchSortChip)

        val searchSortState = SearchSortState()
        val searchScopeState = SearchScopeState()
        val searchVisibility = SearchVisibility()
        val searchStreamOwners = SearchStreamOwners()
        val itemStats = ItemStatsIndex()
        val searchResultOrdering = SearchResultOrdering.from(
            SearchOrder.RELEVANCE,
            itemStats,
            classLoader,
            targets,
            MinimumRatings.ONE_HUNDRED,
        ) { node -> searchSortState.orderFor(searchStreamOwners.nodeOwner(node)) }

        val hooks = SearchSortInstallation { error ->
            PatcherLog.error(error) { "PlayStore: search sort failure" }
        }
        val refresh = SearchStreamRefresh.from(
            classLoader,
            targets,
            root,
            searchStreamOwners,
            searchResultOrdering,
            policy,
            searchSortState::isActive,
            searchSortState::nativeGeneration,
            searchSortState::isNativeGenerationCurrent,
            searchScopeState::token,
            searchScopeState::isCurrent,
            searchVisibility.state,
            { message -> Toast.makeText(appContext, message, Toast.LENGTH_LONG).show() },
            searchSortState::attempt,
            searchSortState::claimFailure,
            { search, attempt, order -> searchSortState.unappliedOrder(search, attempt) == order },
            hooks,
        )
        val itemStatsStore = ItemStatsStore(
            File(appContext.cacheDir, "playstore-adblock-item-stats.json"),
            itemStats,
            hooks,
        )
        hooks.install(startAfterActivation = itemStatsStore::start) {
            hooks.onRollback(itemStatsStore::stop)
            ItemStatsRecorder.install(
                hooks,
                classLoader,
                stats,
                targets.protobufToByteArrayMethod.resolve(classLoader),
                itemStats,
                itemStatsStore,
            )
            SearchRootFilter.install(
                hooks,
                classLoader,
                targets,
                root,
                searchResultOrdering,
                searchStreamOwners,
                refresh,
            )
            SearchSortFilter.install(
                hooks,
                classLoader,
                targets,
                chip,
                searchSortState,
                searchScopeState,
                searchStreamOwners,
                root,
                refresh,
            )
        }
    }

    fun ensureNavHooks(appContext: Application, classLoader: ClassLoader) {
        if (!navHooksInstalled.compareAndSet(false, true)) return
        val targets = resolveOptionalTargets(appContext, setOf(OptionalGroup.PERSISTENT_NAV))?.persistentNav ?: return
        runCatching {
            PersistentNavFilter.install(appContext, classLoader, ::currentSettings, targets)
        }.onFailure {
            PatcherLog.error(it) { "PlayStore: PersistentNavFilter failed" }
        }
    }

    fun ensureManageAppsHooks(appContext: Application, classLoader: ClassLoader) {
        if (!manageAppsHooksInstalled.compareAndSet(false, true)) return
        val targets = resolveOptionalTargets(appContext, setOf(OptionalGroup.MANAGE_APPS))?.manageApps ?: return
        runCatching {
            ManageAppsFilter.install(classLoader, ::currentSettings, targets)
        }.onFailure {
            PatcherLog.error(it) { "PlayStore: ManageAppsFilter failed" }
        }
    }

    fun ensureSelfUpdateHooks(appContext: Application, classLoader: ClassLoader) {
        if (!selfUpdateHooksInstalled.compareAndSet(false, true)) return
        val targets = resolveOptionalTargets(appContext, setOf(OptionalGroup.SELF_UPDATE))?.selfUpdate ?: return
        runCatching {
            SelfUpdateFilter.install(classLoader, currentSettings(), targets)
        }.onFailure {
            PatcherLog.error(it) { "PlayStore: SelfUpdateFilter failed" }
        }
    }

    fun ensureAmoledHooks(appContext: Application) {
        if (!amoledHooksInstalled.compareAndSet(false, true)) return
        runCatching {
            AmoledThemeFilter.install(appContext)
        }.onFailure {
            PatcherLog.error(it) { "PlayStore: AmoledThemeFilter failed" }
        }
    }

    fun ensureAccountMenuHooks(appContext: Application, classLoader: ClassLoader) {
        if (!accountMenuHooksInstalled.compareAndSet(false, true)) return
        val targets = resolveOptionalTargets(appContext, setOf(OptionalGroup.ACCOUNT_MENU))?.accountMenu ?: return
        runCatching {
            AccountMenuFilter.install(appContext, classLoader, ::currentSettings, targets)
        }.onFailure {
            PatcherLog.error(it) { "PlayStore: AccountMenuFilter failed" }
        }
    }
}

private class DynamicRemovalPolicy(
    private val sponsored: PresentationClassifier,
    private val classLoader: ClassLoader,
    private val targets: ResolvedTargets.Resolved,
) : RemovalPolicy {
    @Volatile
    private var cachedSignature: Set<FilterSwitch>? = null
    @Volatile
    private var cachedFullPolicy: FullRemovalPolicy? = null

    private fun activePolicy(): RemovalPolicy {
        val current = PlayStoreRuntime.enabledSwitches.toSet()
        val hasContentFlags = current.any {
            it == FilterSwitch.HIDE_LIVE_OPS ||
                it == FilterSwitch.HIDE_PRE_REGISTRATION_GAMES ||
                it == FilterSwitch.HIDE_SEARCH_PROMOTIONS ||
                it == FilterSwitch.HIDE_APP_RECOMMENDATIONS
        }
        if (!hasContentFlags) return sponsored
        if (cachedSignature != current || cachedFullPolicy == null) {
            cachedSignature = current
            cachedFullPolicy = runCatching {
                FullRemovalPolicy.from(sponsored, classLoader, targets, PlayStoreRuntime.currentSettings())
            }.onFailure {
                PatcherLog.error(it) { "PlayStore: FullRemovalPolicy.from failed" }
            }.getOrNull()
        }
        return cachedFullPolicy ?: sponsored
    }

    override fun classify(presentation: Any): Int = activePolicy().classify(presentation)

    override fun isRemovable(case: Int): Boolean {
        if (!PlayStoreRuntime.hideAdsEnabled && sponsored.isAd(case)) return false
        return activePolicy().isRemovable(case)
    }

    override fun caseName(case: Int): String = activePolicy().caseName(case)

    override fun isUserFilter(case: Int): Boolean = activePolicy().isUserFilter(case)

    override fun strippedPresentation(presentation: Any, editor: ProtoEditor): Any? =
        activePolicy().strippedPresentation(presentation, editor)
}

private fun streamSwitchPatch(
    name: String,
    description: String,
    switch: FilterSwitch,
): Patch = patch(name = name, description = description, use = false) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(switch)
        PlayStoreRuntime.ensureStreamHooks(appContext, classLoader, installSearchExtras = false)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: $name hook failed" }
    }
}

private fun accountMenuPatch(
    name: String,
    description: String,
    switch: FilterSwitch,
): Patch = patch(name = name, description = description, use = false) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(switch)
        PlayStoreRuntime.ensureAccountMenuHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: $name hook failed" }
    }
}

private fun manageAppsPatch(
    name: String,
    description: String,
    switch: FilterSwitch,
): Patch = patch(name = name, description = description, use = false) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(switch)
        PlayStoreRuntime.ensureManageAppsHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: $name hook failed" }
    }
}

private fun navTabPatch(
    name: String,
    description: String,
    switch: FilterSwitch,
): Patch = patch(name = name, description = description, use = false) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(switch)
        PlayStoreRuntime.ensureNavHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: $name hook failed" }
    }
}

private fun startTabPatch(
    name: String,
    description: String,
    tab: StartTab,
): Patch = patch(name = name, description = description, use = false) {
    runCatching {
        if (PlayStoreRuntime.startTab == StartTab.UNCHANGED) {
            PlayStoreRuntime.startTab = tab
        }
        PlayStoreRuntime.ensureNavHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: $name hook failed" }
    }
}

val HideAdsPatch = patch(
    name = "Hide ads",
    description = "Removes sponsored app cards, ad clusters, promoted search suggestions, and spotlight banners in Google Play Store.",
    use = true,
) {
    runCatching {
        PlayStoreRuntime.hideAdsEnabled = true
        PlayStoreRuntime.ensureStreamHooks(appContext, classLoader, installSearchExtras = true)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: Hide ads hook failed" }
    }
}

val HideLiveOpsPatch = streamSwitchPatch(
    name = "Hide editorial promotions",
    description = "Hides large editorial promotion cards and in-app event banners.",
    switch = FilterSwitch.HIDE_LIVE_OPS,
)

val HidePreRegistrationGamesPatch = streamSwitchPatch(
    name = "Hide pre-registration games",
    description = "Hides pre-registration game shelves from the Games feed.",
    switch = FilterSwitch.HIDE_PRE_REGISTRATION_GAMES,
)

val HideSearchPromotionsPatch = streamSwitchPatch(
    name = "Hide promoted search shelves",
    description = "Hides promoted recommendation shelves inside Play Store search results.",
    switch = FilterSwitch.HIDE_SEARCH_PROMOTIONS,
)

val HideAppRecommendationsPatch = streamSwitchPatch(
    name = "Hide app recommendations",
    description = "Hides You might also like, More apps to try, Featured stories, and Community posts shelves on app pages.",
    switch = FilterSwitch.HIDE_APP_RECOMMENDATIONS,
)

val SortSearchResultsPatch = patch(
    name = "Sort search results",
    description = "Adds a Sort filter chip to phone search results with Most downloaded and Highest rated options.",
    use = false,
) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(FilterSwitch.SORT_SEARCH_RESULTS)
        PlayStoreRuntime.ensureSearchSortHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: Sort search results hook failed" }
    }
}

val HideNotificationBadgePatch = accountMenuPatch(
    name = "Hide notification badge",
    description = "Hides the unread notification dot on your profile avatar.",
    switch = FilterSwitch.SUPPRESS_NOTIFICATION_BADGE,
)

val HideHelpFeedbackPatch = accountMenuPatch(
    name = "Hide Help & feedback",
    description = "Hides the Help & feedback entry from the account menu.",
    switch = FilterSwitch.HIDE_HELP,
)

val HidePersonalizationPatch = accountMenuPatch(
    name = "Hide personalization",
    description = "Hides the Personalization in Google Play entry from the account menu.",
    switch = FilterSwitch.HIDE_PERSONALIZATION,
)

val HidePlayPointsReminderPatch = accountMenuPatch(
    name = "Hide Play Points reminder",
    description = "Hides the Play Points promotional card from the account menu.",
    switch = FilterSwitch.HIDE_PLAY_POINTS_REMINDER,
)

val HidePlayPointsPatch = accountMenuPatch(
    name = "Hide Play Points",
    description = "Hides the Play Points card and tier status from the account menu.",
    switch = FilterSwitch.HIDE_PLAY_POINTS,
)

val HideShopDevicesPatch = accountMenuPatch(
    name = "Hide Shop devices",
    description = "Hides the Shop devices entry from the account menu.",
    switch = FilterSwitch.HIDE_SHOP_DEVICES,
)

val HideNotificationsOffersPatch = accountMenuPatch(
    name = "Hide Notifications & offers",
    description = "Hides the Notifications & offers entry from the account menu.",
    switch = FilterSwitch.HIDE_NOTIFICATIONS,
)

val HidePaymentsSubscriptionsPatch = accountMenuPatch(
    name = "Hide Payments & subscriptions",
    description = "Hides the Payments & subscriptions entry from the account menu.",
    switch = FilterSwitch.HIDE_PAYMENTS_AND_SUBSCRIPTIONS,
)

val HideExperimentalFeaturesPatch = accountMenuPatch(
    name = "Hide experimental features",
    description = "Hides the Try experimental features entry from the account menu.",
    switch = FilterSwitch.HIDE_EXPERIMENTAL_FEATURES,
)

val HideLibraryPatch = accountMenuPatch(
    name = "Hide Library",
    description = "Hides the Library entry from the account menu.",
    switch = FilterSwitch.HIDE_LIBRARY,
)

val HidePlayPassPatch = accountMenuPatch(
    name = "Hide Play Pass",
    description = "Hides the Play Pass entry from the account menu.",
    switch = FilterSwitch.HIDE_PLAY_PASS,
)

val HidePlayProtectPatch = manageAppsPatch(
    name = "Hide Play Protect",
    description = "Hides the Play Protect row and card in Manage apps & device.",
    switch = FilterSwitch.HIDE_PLAY_PROTECT,
)

val HideDeviceSyncPatch = manageAppsPatch(
    name = "Hide device sync",
    description = "Hides the Sync apps to devices card in Manage apps & device.",
    switch = FilterSwitch.HIDE_DEVICE_SYNC,
)

val HideRatingsReviewsPatch = manageAppsPatch(
    name = "Hide Ratings & reviews",
    description = "Hides the Ratings & reviews prompt section in Manage apps & device.",
    switch = FilterSwitch.HIDE_RATINGS_AND_REVIEWS,
)

val HideContributionsPatch = manageAppsPatch(
    name = "Hide Contributions",
    description = "Hides the Contributions section in Manage apps & device.",
    switch = FilterSwitch.HIDE_CONTRIBUTIONS,
)

val MinimalSearchHomePatch = patch(
    name = "Minimal search home",
    description = "Opens Play Store on a clean Search tab and hides visual category clusters on the Search landing page.",
    use = false,
) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(FilterSwitch.MINIMAL_SEARCH_HOME)
        PlayStoreRuntime.startTab = StartTab.SEARCH
        PlayStoreRuntime.ensureNavHooks(appContext, classLoader)
        PlayStoreRuntime.ensureManageAppsHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: Minimal search home hook failed" }
    }
}

val HideGamesTabPatch = navTabPatch(
    name = "Hide Games tab",
    description = "Hides the Games tab from the bottom navigation bar.",
    switch = FilterSwitch.HIDE_GAMES_TAB,
)

val HideAppsTabPatch = navTabPatch(
    name = "Hide Apps tab",
    description = "Hides the Apps tab from the bottom navigation bar.",
    switch = FilterSwitch.HIDE_APPS_TAB,
)

val HideBooksTabPatch = navTabPatch(
    name = "Hide Books tab",
    description = "Hides the Books tab from the bottom navigation bar.",
    switch = FilterSwitch.HIDE_BOOKS_TAB,
)

val HideYouTabPatch = navTabPatch(
    name = "Hide You tab",
    description = "Hides the You tab from the bottom navigation bar.",
    switch = FilterSwitch.HIDE_YOU_TAB,
)

val HideOffersTabPatch = navTabPatch(
    name = "Hide Offers tab",
    description = "Hides the Offers tab from the bottom navigation bar.",
    switch = FilterSwitch.HIDE_OFFERS_TAB,
)

val OpenOnGamesTabPatch = startTabPatch(
    name = "Open on Games tab",
    description = "Opens Play Store on the Games tab by default.",
    tab = StartTab.GAMES,
)

val OpenOnAppsTabPatch = startTabPatch(
    name = "Open on Apps tab",
    description = "Opens Play Store on the Apps tab by default.",
    tab = StartTab.APPS,
)

val OpenOnBooksTabPatch = startTabPatch(
    name = "Open on Books tab",
    description = "Opens Play Store on the Books tab by default.",
    tab = StartTab.BOOKS,
)

val OpenOnYouTabPatch = startTabPatch(
    name = "Open on You tab",
    description = "Opens Play Store on the You tab by default.",
    tab = StartTab.YOU,
)

val BlockSelfUpdatesPatch = patch(
    name = "Block self-updates",
    description = "Prevents Google Play Store from updating itself while keeping other app updates active.",
    use = false,
) {
    runCatching {
        PlayStoreRuntime.enabledSwitches.add(FilterSwitch.BLOCK_STORE_SELF_UPDATES)
        PlayStoreRuntime.ensureSelfUpdateHooks(appContext, classLoader)
    }.onFailure {
        PatcherLog.error(it) { "PlayStore: Block self-updates hook failed" }
    }
}

val AmoledThemePatch = patch(
    name = "AMOLED theme",
    description = "Replaces dark gray Play Store backgrounds and surfaces with true black in dark mode.",
    use = false,
) {
    PlayStoreRuntime.ensureAmoledHooks(appContext)
}

val PlayStorePatches = arrayOf(
    HideAdsPatch,
    HideLiveOpsPatch,
    HidePreRegistrationGamesPatch,
    HideSearchPromotionsPatch,
    HideAppRecommendationsPatch,
    SortSearchResultsPatch,
    HideNotificationBadgePatch,
    HideHelpFeedbackPatch,
    HidePersonalizationPatch,
    HidePlayPointsReminderPatch,
    HidePlayPointsPatch,
    HideShopDevicesPatch,
    HideNotificationsOffersPatch,
    HidePaymentsSubscriptionsPatch,
    HideExperimentalFeaturesPatch,
    HideLibraryPatch,
    HidePlayPassPatch,
    HidePlayProtectPatch,
    HideDeviceSyncPatch,
    HideRatingsReviewsPatch,
    HideContributionsPatch,
    MinimalSearchHomePatch,
    OpenOnGamesTabPatch,
    OpenOnAppsTabPatch,
    OpenOnBooksTabPatch,
    OpenOnYouTabPatch,
    HideGamesTabPatch,
    HideAppsTabPatch,
    HideBooksTabPatch,
    HideYouTabPatch,
    HideOffersTabPatch,
    BlockSelfUpdatesPatch,
    AmoledThemePatch,
)
