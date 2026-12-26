// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.full.PersistentNavTargets
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSettings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSwitch
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.StartTab
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

object PersistentNavFilter {
    fun install(
        application: Application,
        classLoader: ClassLoader,
        settingsProvider: () -> FilterSettings,
        targets: PersistentNavTargets,
    ): Boolean {
        val constructor = targets.navConstructor.resolve(classLoader)
        val itemTypeField = targets.navItemTypeField.resolve(classLoader)
        val primaryCallbackField = targets.navPrimaryCallbackField.resolve(classLoader)
        val secondaryCallbackField = targets.navSecondaryCallbackField.resolve(classLoader)
        val actionConstructor = targets.navActionConstructor.resolve(classLoader)
        val callbackMethod = targets.navCallbackMethod.resolve(classLoader)
        val actionArguments =
            NavActionArguments.resolve(
                actionConstructor,
                primaryCallbackField,
                secondaryCallbackField,
            )
        val callbackClass = callbackMethod.declaringClass
        require(
            callbackClass.isInterface,
        ) { "nav callback ${callbackClass.name} is not an interface" }
        val navHidden = targets.navHiddenInstanceField?.resolve(classLoader)?.get(null)
        val positions = NavArguments.of(constructor, actionConstructor.declaringClass, navHidden)

        installLaunchTracking(application, classLoader) {
            runPendingRecovery(callbackMethod)
        }

        val pendingPlan = ThreadLocal<Array<Any?>?>()
        XposedBridge.hookMethod(
            constructor,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    pendingPlan.remove()
                    val original = param.args.getOrNull(positions.items) as? List<*> ?: return
                    val selected = param.args.getOrNull(positions.selected) as? Int ?: return
                    recovery.onSelected(selected)
                    val previousSelected = lastSelected.getAndSet(selected)
                    val indexed =
                        original.mapIndexedNotNull { index, item ->
                            item?.let { value -> IndexedValue(index, value) }
                        }
                    val settings = settingsProvider()
                    val hiddenTypes = settings.hiddenTabs().mapTo(mutableSetOf(), StartTab::name)
                    val startTab = settings.startTab.name
                    val hideBarWithOneTab = navHidden != null && settings.isOn(FilterSwitch.MINIMAL_SEARCH_HOME)
                    val retained =
                        indexed.filterNot { item ->
                            enumName(itemTypeField.get(item.value)) in hiddenTypes
                        }
                    if (retained.isEmpty()) return

                    val generation = launchGeneration.get()
                    val now = SystemClock.elapsedRealtime()
                    val isExternalNavigation =
                        now < externalNavigationDeadline.get() || recovery.protectsNavigation()
                    val applyStartTab = !isExternalNavigation && now < startTabDeadline.get()
                    val recoveryToken = recovery.consumeRequest()
                    val hideBar = hideBarWithOneTab && retained.size == 1
                    if (retained.size == indexed.size &&
                        !applyStartTab &&
                        !isExternalNavigation &&
                        !hideBar
                    ) {
                        return
                    }
                    val externalRecoveryRequested = isExternalNavigation && recoveryToken != null
                    val originalIndices = retained.map { it.index }
                    val plan =
                        NavSelectionPlanner.plan(
                            retainedTypes =
                                retained.map { item ->
                                    enumName(itemTypeField.get(item.value))
                                },
                            retainedIndices = originalIndices,
                            selected = selected,
                            startTab = startTab,
                            applyStartTab = applyStartTab,
                            isExternalNavigation = isExternalNavigation,
                            externalRecoveryRequested = externalRecoveryRequested,
                            previousSelected = previousSelected,
                        )
                    if (plan.consumesStartTab) {
                        startTabDeadline.set(0L)
                    }
                    val originalAction = param.args.getOrNull(positions.action) ?: return
                    val originalCallback = primaryCallbackField.get(originalAction)
                    if (retained.size != indexed.size) {
                        val filteredCallback =
                            filteredCallback(
                                classLoader,
                                callbackMethod,
                                originalCallback,
                                originalIndices,
                            )
                        param.args[positions.items] = retained.map { it.value }
                        param.args[positions.action] =
                            actionConstructor.newInstance(
                                *actionArguments.values(
                                    filteredCallback,
                                    secondaryCallbackField.get(originalAction),
                                ),
                            )
                    }
                    param.args[positions.selected] = plan.selectedPosition
                    if (hideBar) positions.visibility?.let { index -> param.args[index] = navHidden }
                    pendingPlan.set(arrayOf(plan, originalCallback, generation, recoveryToken))
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val info = pendingPlan.get() ?: return
                    pendingPlan.remove()
                    val plan = info[0] as NavSelectionPlanner.Plan
                    val originalCallback = info[1]
                    val generation = info[2] as Long
                    val recoveryToken = info[3] as Long?
                    plan.navigateToIndex?.let { index ->
                        navigateBeforeReturning(generation) {
                            callbackMethod.invoke(originalCallback, index)
                        }
                    }
                    latestCallback.set(originalCallback)
                    if (plan.leavesApp) {
                        // Only leave the app if the user actually pressed Back recently.
                        // Switching accounts (swipe-down or account menu) also re-emits the hidden
                        // home tab index (0) while the stand-in tab is selected, which otherwise
                        // calls moveTaskToBack(true) and closes Play Store to the home screen.
                        val recentBack =
                            SystemClock.elapsedRealtime() - lastBackPressMs.get() <= 1500L
                        if (recentBack) {
                            lastBackPressMs.set(0L)
                            Handler(Looper.getMainLooper()).post {
                                if (launchGeneration.get() != generation) return@post
                                resumedMain.get()?.get()?.moveTaskToBack(true)
                            }
                        }
                    }
                    // Do not schedule ExternalRecovery tab-switch callbacks for external links:
                    // invoking callbackMethod after construction/resume navigates away from the
                    // target app details page back to the Play Store home tab.
                }
            },
        )
        return true
    }

    private class NavArguments(
        val items: Int,
        val selected: Int,
        val action: Int,
        val visibility: Int?,
    ) {
        companion object {
            fun of(
                constructor: Constructor<*>,
                actionClass: Class<*>,
                navHidden: Any?,
            ): NavArguments {
                val types = constructor.parameterTypes

                fun single(
                    role: String,
                    matches: (Class<*>) -> Boolean,
                ): Int {
                    val indices = types.indices.filter { index -> matches(types[index]) }
                    return requireNotNull(indices.singleOrNull()) {
                        "nav constructor $role parameters=${indices.size}"
                    }
                }

                return NavArguments(
                    items = single("list") { type -> List::class.java.isAssignableFrom(type) },
                    selected = single("int") { type -> type == Int::class.javaPrimitiveType },
                    action = single("action") { type -> type.isAssignableFrom(actionClass) },
                    visibility =
                        navHidden?.let { hidden ->
                            single("visibility") { type -> type.isInstance(hidden) }
                        },
                )
            }
        }
    }

    private fun filteredCallback(
        classLoader: ClassLoader,
        callbackMethod: Method,
        originalCallback: Any?,
        originalIndices: List<Int>,
    ): Any =
        Proxy.newProxyInstance(
            classLoader,
            arrayOf(callbackMethod.declaringClass),
        ) { proxy, method, args ->
            when (method.name) {
                callbackMethod.name -> {
                    val originalIndex =
                        (args?.firstOrNull() as? Int)?.let(
                            originalIndices::getOrNull,
                        )
                    originalIndex?.let { index -> callbackMethod.invoke(originalCallback, index) }
                }

                "toString" -> {
                    "FilteredPersistentNavCallback"
                }

                "hashCode" -> {
                    System.identityHashCode(proxy)
                }

                "equals" -> {
                    proxy === args?.firstOrNull()
                }

                else -> {
                    method.invoke(originalCallback, *(args ?: emptyArray()))
                }
            }
        }

    private fun runPendingRecovery(callbackMethod: Method) {
        val index = recovery.takeRecovery() ?: return
        val callback = latestCallback.get() ?: return
        try {
            if (PatcherLog.verbose) PatcherLog.info { "PlayStore: external recovery index=$index" }
            callbackMethod.invoke(callback, index)
        } catch (exception: ReflectiveOperationException) {
            PatcherLog.info(exception) { "PlayStore: external navigation recovery failed" }
        }
    }

    private fun installLaunchTracking(
        application: Application,
        classLoader: ClassLoader,
        onMainResumedAfterOverlay: () -> Unit,
    ) {
        val mainActivityClass = classLoader.loadClass(mainActivityName(application))
        val mainHandler = Handler(Looper.getMainLooper())
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityPreCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) {
                    // A recreated activity (rotation, process restore) is not a new launch.
                    if (savedInstanceState != null) return
                    val intent = activity.intent
                    val isExternalIntent = isExternalIntent(intent)
                    if (!mainActivityClass.isInstance(activity) && !isExternalIntent) {
                        return
                    }
                    lastSelected.set(null)
                    updateLaunchState(intent, newTask = true)
                }

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) {
                    if (mainActivityClass.isInstance(activity)) {
                        resumedMain.set(WeakReference(activity))
                    }
                    if (recovery.onActivityResumed(mainActivityClass.isInstance(activity))) {
                        mainHandler.postAtFrontOfQueue(onMainResumedAfterOverlay)
                    }
                }

                override fun onActivityPaused(activity: Activity) {
                    if (resumedMain.get()?.get() === activity) resumedMain.set(null)
                }

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )

        generateSequence(mainActivityClass as Class<*>) { type -> type.superclass }
            .flatMap { type -> type.declaredMethods.asSequence() }
            .filter { method ->
                method.name == "onNewIntent" &&
                    method.parameterTypes.contentEquals(arrayOf(Intent::class.java))
            }.distinct()
            .forEach { method ->
                method.isAccessible = true
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            updateLaunchState(param.args.getOrNull(0) as? Intent, newTask = false)
                        }
                    },
                )
            }
        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onBackPressed",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (mainActivityClass.isInstance(param.thisObject)) {
                            lastBackPressMs.set(SystemClock.elapsedRealtime())
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "dispatchKeyEvent",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val ev = param.args.getOrNull(0) as? android.view.KeyEvent ?: return
                        if (ev.keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                            mainActivityClass.isInstance(param.thisObject)
                        ) {
                            lastBackPressMs.set(SystemClock.elapsedRealtime())
                        }
                    }
                },
            )
        }
    }

    private fun isExternalIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_VIEW ||
            action == "afwapp.android.intent.action.VIEW" ||
            action == "com.google.android.finsky.DETAILS" ||
            action == Intent.ACTION_SEARCH ||
            action == "android.nfc.action.NDEF_DISCOVERED"
    }

    private fun updateLaunchState(
        intent: Intent?,
        newTask: Boolean,
    ) {
        val now = SystemClock.elapsedRealtime()
        val externalIntent = isExternalIntent(intent)
        // A launch starts a new tab history: its first hidden home tab is no Back.
        if (externalIntent || intent?.action == Intent.ACTION_MAIN) {
            lastSelected.set(null)
        }
        when {
            externalIntent -> {
                launchGeneration.incrementAndGet()
                externalNavigationDeadline.set(now + EXTERNAL_NAVIGATION_GRACE_MILLIS)
                recovery.onExternalLink()
                startTabDeadline.set(0L)
            }

            intent?.action == Intent.ACTION_MAIN &&
                intent.hasCategory(
                    Intent.CATEGORY_LAUNCHER,
                )
            -> {
                launchGeneration.incrementAndGet()
                externalNavigationDeadline.set(0L)
                recovery.onLauncherLaunch()
                // The start tab is a launch preference: apply it once for a fresh launcher
                // launch, never again while the user moves between tabs.
                if (newTask) startTabDeadline.set(now + START_TAB_WINDOW_MILLIS)
            }
        }
    }

    /** Enum constant name; enums are compared by name, never by an overridable toString. */
    private fun enumName(value: Any?): String? = (value as? Enum<*>)?.name

    private fun mainActivityName(application: Application): String {
        val component =
            requireNotNull(
                application.packageManager
                    .getLaunchIntentForPackage(application.packageName)
                    ?.component,
            ) { "Play Store launcher activity not found" }
        val info = application.packageManager.getActivityInfo(component, 0)
        return info.targetActivity ?: info.name
    }

    private fun navigateBeforeReturning(
        generation: Long,
        action: () -> Unit,
    ) {
        navigation.submit {
            if (launchGeneration.get() != generation) return@submit
            try {
                action()
            } catch (exception: InvocationTargetException) {
                PatcherLog.info(exception) { "PlayStore: start tab navigation failed" }
            } catch (exception: IllegalAccessException) {
                PatcherLog.info(exception) { "PlayStore: start tab navigation failed" }
            }
        }
    }

    private val navigation =
        PendingNavigation { action ->
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action()
                true
            } else {
                Handler(Looper.getMainLooper()).postAtFrontOfQueue(action)
            }
        }
    private val launchGeneration = AtomicLong(0L)
    private val externalNavigationDeadline = AtomicLong(0L)
    private val recovery = ExternalRecovery()
    private val latestCallback = AtomicReference<Any?>(null)

    // The tab selected by the previous navigation model, to recognize Back to a hidden home tab.
    private val lastBackPressMs = AtomicLong(0L)
    private val lastSelected = AtomicReference<Int?>(null)
    private val resumedMain = AtomicReference<WeakReference<Activity>?>(null)
    private val startTabDeadline = AtomicLong(0L)

    private const val EXTERNAL_NAVIGATION_GRACE_MILLIS = 2_000L

    private class ExternalRecovery {
        @Volatile private var requestToken: Long? = null
        @Volatile private var plannedIndex: Int? = null
        @Volatile private var plannedToken: Long? = null
        @Volatile private var protectNav = false
        private val gen = AtomicLong(0L)

        fun onExternalLink() {
            requestToken = gen.incrementAndGet()
            plannedIndex = null
            plannedToken = null
            protectNav = true
        }

        fun onLauncherLaunch() {
            requestToken = null
            plannedIndex = null
            plannedToken = null
            protectNav = false
        }

        fun onSelected(selected: Int) {
            if (selected < 0) protectNav = false
        }

        fun protectsNavigation(): Boolean = protectNav

        fun consumeRequest(): Long? {
            val t = requestToken
            requestToken = null
            return t
        }

        fun plan(index: Int, token: Long): Boolean {
            plannedIndex = index
            plannedToken = token
            return true
        }

        fun takeRecovery(): Int? {
            val idx = plannedIndex ?: return null
            plannedIndex = null
            plannedToken = null
            protectNav = false
            return idx
        }

        fun onActivityResumed(isMain: Boolean): Boolean = isMain && plannedIndex != null
    }
    private const val START_TAB_WINDOW_MILLIS = 10_000L
}
