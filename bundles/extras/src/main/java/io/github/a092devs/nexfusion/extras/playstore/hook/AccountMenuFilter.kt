// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.full.AccountMenuTargets
import io.github.a092devs.nexfusion.extras.playstore.full.HeaderCardTargets
import io.github.a092devs.nexfusion.extras.playstore.full.LabeledActionTargets
import io.github.a092devs.nexfusion.extras.playstore.full.ResourcePair
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSettings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSwitch
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Locale

object AccountMenuFilter {
    fun install(
        context: Context,
        classLoader: ClassLoader,
        settingsProvider: () -> FilterSettings,
        targets: AccountMenuTargets,
    ): Boolean {
        targets.unresolved.forEach { reason ->
            PatcherLog.info { "PlayStore: account menu unresolved reason=$reason" }
        }
        var installed = false
        installed =
            installFeature("common actions") {
                val roleField =
                    requireNotNull(
                        targets.actionRoleField,
                    ) { "account action role field unresolved" }
                installCommonActions(
                    classLoader,
                    targets,
                    roleField.resolve(classLoader),
                    settingsProvider,
                )
            } || installed
        installed =
            installFeature("labeled actions") {
                val labeled =
                    requireNotNull(targets.labeledActions) { "labeled actions unresolved" }
                val hiddenIcons by lazy {
                    val hiddenActionLabels = actionLabels.filterKeys(settingsProvider()::isOn).values.toSet()
                    if (hiddenActionLabels.isEmpty()) emptySet()
                    else iconsLabeled(context, labeled.labelIcons, DRAWABLE, hiddenActionLabels)
                }
                installLabeledActions(classLoader, labeled) { hiddenIcons }
            } || installed
        installed =
            installFeature("Play Points card") {
                val cards = requireNotNull(targets.headerCards) { "header cards unresolved" }
                val hiddenIcons by lazy {
                    val labels = buildSet {
                        if (settingsProvider().isOn(FilterSwitch.HIDE_PLAY_POINTS_REMINDER)) {
                            add(PLAY_POINTS_CARD_TITLE)
                        }
                        if (settingsProvider().isOn(FilterSwitch.HIDE_PLAY_POINTS)) {
                            add(PLAY_POINTS_CARD_TITLE)
                            add(PLAY_POINTS_LABEL)
                        }
                    }
                    if (labels.isEmpty()) emptySet()
                    else iconsLabeled(context, cards.titleIcons, RAW, labels, allowEmpty = true)
                }
                installHeaderCards(classLoader, cards, settingsProvider) { hiddenIcons }
            } || installed
        installed =
            installFeature("notification badge") {
                val constructor =
                    requireNotNull(targets.notificationTopBarConstructor) {
                        "notification top bar constructor unresolved"
                    }.resolve(classLoader)
                val badgeType =
                    requireNotNull(targets.notificationBadgeTypeName) {
                        "notification badge type unresolved"
                    }
                val badgeIndex =
                    requireNotNull(
                        constructor.parameterTypes.indices.singleOrNull { index ->
                            constructor.parameterTypes[index].name == badgeType
                        },
                    ) { "notification badge parameter missing or ambiguous" }
                // Never null out param.args[badgeIndex] inside notificationTopBarConstructor:
                // Play Store 55.x dereferences that badge object on account switch / swipe-down
                // (causing NPEs in cpkb.ob() / azde.b()). Instead, hide badge views safely in UI.
                XposedBridge.hookAllMethods(
                    View::class.java,
                    "setVisibility",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            runCatching {
                                if (!settingsProvider().isOn(FilterSwitch.SUPPRESS_NOTIFICATION_BADGE)) return
                                val v = param.thisObject as? View ?: return
                                val vis = param.args.getOrNull(0) as? Int ?: return
                                if (vis == View.VISIBLE && isOneGoogleBadgeView(v)) {
                                    param.args[0] = View.GONE
                                }
                            }
                        }
                    },
                )
            } || installed
        if (targets.actionRoleField == null || targets.labeledActions == null) {
            installed =
                installFeature("Bento account menu fallback") {
                    installBentoAccountMenuFallback(classLoader, settingsProvider)
                } || installed
        }
        return installed
    }

    private inline fun installFeature(
        name: String,
        install: () -> Unit,
    ): Boolean =
        try {
            install()
            true
        } catch (exception: Exception) {
            PatcherLog.info(exception) { "PlayStore: account menu $name unavailable" }
            false
        } catch (error: LinkageError) {
            PatcherLog.info(error) { "PlayStore: account menu $name unavailable" }
            false
        }

    private fun installCommonActions(
        classLoader: ClassLoader,
        targets: AccountMenuTargets,
        roleField: Field,
        settingsProvider: () -> FilterSettings,
    ) {
        val featuresClass = classLoader.loadClass(requireNotNull(targets.featuresClassName))
        val immutableListClass =
            classLoader.loadClass(
                requireNotNull(targets.immutableListClassName),
            )
        val constructor =
            featuresClass.declaredConstructors
                .single { candidate ->
                    candidate.parameterTypes.count(immutableListClass::equals) == 1
                }.apply { isAccessible = true }
        val actionsIndex = constructor.parameterTypes.indexOf(immutableListClass)
        val immutableCopy = immutableCopy(immutableListClass)
        val actionClass = roleField.declaringClass
        XposedBridge.hookMethod(
            constructor,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val settings = settingsProvider()
                    val hiddenRoles = buildSet {
                        if (settings.isOn(FilterSwitch.HIDE_HELP)) add(HELP_AND_FEEDBACK)
                        if (settings.isOn(FilterSwitch.HIDE_PERSONALIZATION)) add(PRIVACY_ADVISOR)
                    }
                    if (hiddenRoles.isEmpty()) return
                    val original = param.args.getOrNull(actionsIndex) as? List<*> ?: return
                    val retained =
                        original.filterNot { item ->
                            actionClass.isInstance(item) &&
                                (roleField.get(item) as? Enum<*>)?.name in hiddenRoles
                        }
                    if (retained.size == original.size) return
                    if (PatcherLog.verbose) {
                        PatcherLog.info { "PlayStore: account common actions removed=${original.size - retained.size}" }
                    }
                    param.args[actionsIndex] = immutableCopy.invoke(null, retained)
                }
            },
        )
    }

    private fun installLabeledActions(
        classLoader: ClassLoader,
        targets: LabeledActionTargets,
        hiddenIconsProvider: () -> Set<Int>,
    ) {
        val actionClass = classLoader.loadClass(targets.actionClassName)
        val intFields =
            actionClass.declaredFields
                .filter { field ->
                    !Modifier.isStatic(field.modifiers) &&
                        field.type == Int::class.javaPrimitiveType
                }.onEach { field -> field.isAccessible = true }
        require(intFields.isNotEmpty()) { "account action has no int fields" }
        val immutableCopy = immutableCopy(classLoader.loadClass(targets.immutableListClassName))
        XposedBridge.hookMethod(
            targets.actionsAccessor.resolve(classLoader),
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val hiddenIcons = hiddenIconsProvider()
                    if (hiddenIcons.isEmpty()) return
                    val original = param.result as? List<*> ?: return
                    val retained =
                        original.filterNot { item ->
                            actionClass.isInstance(item) &&
                                intFields.any { field -> field.getInt(item) in hiddenIcons }
                        }
                    if (retained.size == original.size) return
                    if (PatcherLog.verbose) {
                        PatcherLog.info { "PlayStore: account actions removed=${original.size - retained.size}" }
                    }
                    param.result = immutableCopy.invoke(null, retained)
                }
            },
        )
    }

    private fun installHeaderCards(
        classLoader: ClassLoader,
        targets: HeaderCardTargets,
        settingsProvider: () -> FilterSettings,
        hiddenIconsProvider: () -> Set<Int>,
    ) {
        val supplying = ThreadLocal<HeaderCardBuild?>()
        val outerStack = ThreadLocal<HeaderCardBuild?>()
        XposedBridge.hookMethod(
            targets.cardIconLoaderMethod.resolve(classLoader),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val build = supplying.get() ?: return
                    val hiddenIcons = hiddenIconsProvider()
                    val iconId = param.args.getOrNull(1) as? Int
                    if (iconId != null && iconId in hiddenIcons) build.hidden = true
                }
            },
        )
        XposedBridge.hookMethod(
            targets.cardSupplierMethod.resolve(classLoader),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    outerStack.set(supplying.get())
                    supplying.set(HeaderCardBuild())
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val build = supplying.get()
                    val outer = outerStack.get()
                    outerStack.remove()
                    supplying.set(outer)
                    val hidePlayPoints = settingsProvider().isOn(FilterSwitch.HIDE_PLAY_POINTS) &&
                        param.result?.toString()?.contains(PLAY_POINTS_LABEL, ignoreCase = true) == true
                    if ((build != null && build.hidden) || hidePlayPoints) {
                        if (PatcherLog.verbose) {
                            PatcherLog.info { "PlayStore: account header card removed" }
                        }
                        param.result = null
                    }
                }
            },
        )
    }

    private fun iconsLabeled(
        context: Context,
        pairs: List<ResourcePair>,
        iconType: String,
        labels: Set<String>,
        allowEmpty: Boolean = false,
    ): Set<Int> {
        val english = englishResources(context)
        val matches =
            pairs.mapNotNull { pair ->
                englishLabel(english, pair, iconType)
                    ?.takeIf(labels::contains)
                    ?.let { label -> label to pair.iconId }
            }
        val missing = labels - matches.mapTo(mutableSetOf()) { it.first }
        if (missing.isNotEmpty()) PatcherLog.info { "PlayStore: account menu labels not found: $missing" }
        if (!allowEmpty) require(matches.isNotEmpty()) { "no $iconType icon labeled $labels" }
        return matches.mapTo(mutableSetOf()) { it.second }
    }

    private fun englishLabel(
        english: Resources,
        pair: ResourcePair,
        iconType: String,
    ): String? =
        try {
            if (english.getResourceTypeName(pair.labelId) == STRING &&
                english.getResourceTypeName(pair.iconId) == iconType
            ) {
                english.getString(pair.labelId)
            } else {
                null
            }
        } catch (_: Resources.NotFoundException) {
            null
        }

    @SuppressLint("AppBundleLocaleChanges")
    private fun englishResources(context: Context): Resources {
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(Locale.US) }
        return context.createConfigurationContext(configuration).resources
    }

    private fun immutableCopy(immutableListClass: Class<*>): Method =
        immutableListClass.declaredMethods
            .single { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == immutableListClass &&
                    method.parameterTypes.contentEquals(arrayOf(Collection::class.java))
            }.apply { isAccessible = true }

    private class HeaderCardBuild {
        var hidden = false
    }

    private val actionLabels =
        mapOf(
            FilterSwitch.HIDE_NOTIFICATIONS to "Notifications & offers",
            FilterSwitch.HIDE_PAYMENTS_AND_SUBSCRIPTIONS to "Payments & subscriptions",
            FilterSwitch.HIDE_PLAY_PROTECT to "Play Protect",
            FilterSwitch.HIDE_EXPERIMENTAL_FEATURES to "Try experimental features",
            FilterSwitch.HIDE_LIBRARY to "Library",
            FilterSwitch.HIDE_PLAY_PASS to "Play Pass",
            FilterSwitch.HIDE_SHOP_DEVICES to "Shop devices",
            FilterSwitch.HIDE_PLAY_POINTS to PLAY_POINTS_LABEL,
        )

    private const val PLAY_POINTS_CARD_TITLE = "Looking for Play Points?"
    private const val PLAY_POINTS_LABEL = "Play Points"
    private const val STRING = "string"
    private const val DRAWABLE = "drawable"
    private const val RAW = "raw"
    private const val PRIVACY_ADVISOR = "PRIVACY_ADVISOR"
    private const val HELP_AND_FEEDBACK = "HELP_AND_FEEDBACK"

    private fun installBentoAccountMenuFallback(
        classLoader: ClassLoader,
        settingsProvider: () -> FilterSettings,
    ) {
        val checkAndCollapse: (TextView) -> Unit = { tv ->
            val settings = settingsProvider()
            val hiddenPrefixes = buildHiddenPrefixes(settings)
            if (hiddenPrefixes.isNotEmpty()) {
                val text = tv.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && hiddenPrefixes.any { prefix ->
                        text.equals(prefix, ignoreCase = true) ||
                            text.startsWith("$prefix ", ignoreCase = true)
                    }
                ) {
                    findAccountMenuRow(tv)?.let { row ->
                        collapseView(row)
                    }
                }
            }
        }

        XposedBridge.hookAllMethods(
            TextView::class.java,
            "setText",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val tv = param.thisObject as? TextView ?: return
                    checkAndCollapse(tv)
                }
            },
        )
        XposedBridge.hookAllMethods(
            TextView::class.java,
            "onAttachedToWindow",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val tv = param.thisObject as? TextView ?: return
                    checkAndCollapse(tv)
                }
            },
        )
    }

    private fun buildHiddenPrefixes(settings: FilterSettings): List<String> = buildList {
        actionLabels.forEach { (switch, label) ->
            if (settings.isOn(switch)) add(label)
        }
        if (settings.isOn(FilterSwitch.HIDE_PLAY_POINTS_REMINDER)) {
            add(PLAY_POINTS_CARD_TITLE)
        }
        if (settings.isOn(FilterSwitch.HIDE_HELP)) {
            add("Help & feedback")
            add("Help and feedback")
        }
        if (settings.isOn(FilterSwitch.HIDE_PERSONALIZATION)) {
            add("Personalization in Play")
        }
    }

    private fun findAccountMenuRow(tv: TextView): View? {
        var current: View? = tv
        var candidateCard: View? = null
        var depth = 0
        while (current != null && depth < 12) {
            val clsName = current.javaClass.name
            if (clsName.contains("onegoogle.accountmenu", ignoreCase = true)) {
                if (clsName.contains("RecyclerView", ignoreCase = true)) {
                    return candidateCard
                }
                candidateCard = current
            }
            val parent = current.parent as? View ?: break
            if (parent.javaClass.name.contains("RecyclerView", ignoreCase = true) &&
                parent.javaClass.name.contains("onegoogle.accountmenu", ignoreCase = true)
            ) {
                return current
            }
            current = parent
            depth++
        }
        return candidateCard
    }

    private fun isOneGoogleBadgeView(view: View): Boolean {
        val name = view.javaClass.name
        if (name.contains("onegoogle", ignoreCase = true) &&
            name.contains("badge", ignoreCase = true)
        ) {
            return true
        }
        val id = view.id
        if (id != View.NO_ID && id != 0) {
            val resName = runCatching { view.resources.getResourceEntryName(id) }.getOrNull()
            if (resName != null && (resName.contains("og_badge", ignoreCase = true) ||
                    resName.contains("account_badge", ignoreCase = true))
            ) {
                return true
            }
        }
        return false
    }

    private fun collapseView(view: View) {
        if (view.visibility != View.GONE) view.visibility = View.GONE
        val lp = view.layoutParams ?: return
        if (lp.height != 0) {
            lp.height = 0
            if (lp is ViewGroup.MarginLayoutParams) {
                lp.topMargin = 0
                lp.bottomMargin = 0
            }
            view.layoutParams = lp
        }
    }
}
