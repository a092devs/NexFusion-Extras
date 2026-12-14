package io.github.a092devs.nexfusion.extras.playstore.hook

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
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
        settings: FilterSettings,
        targets: AccountMenuTargets,
    ): Boolean {
        targets.unresolved.forEach { reason ->
            PatcherLog.info { "PlayStore: account menu unresolved reason=$reason" }
        }
        var installed = false
        val hiddenRoles =
            buildSet {
                if (settings.isOn(FilterSwitch.HIDE_HELP)) add(HELP_AND_FEEDBACK)
                if (settings.isOn(FilterSwitch.HIDE_PERSONALIZATION)) add(PRIVACY_ADVISOR)
            }
        if (hiddenRoles.isNotEmpty()) {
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
                        hiddenRoles,
                    )
                }
        }
        val hiddenActionLabels = actionLabels.filterKeys(settings::isOn).values.toSet()
        if (hiddenActionLabels.isNotEmpty()) {
            val labeledInstalled =
                installFeature("labeled actions") {
                    val labeled =
                        requireNotNull(targets.labeledActions) { "labeled actions unresolved" }
                    val hiddenIcons =
                        iconsLabeled(context, labeled.labelIcons, DRAWABLE, hiddenActionLabels)
                    installLabeledActions(classLoader, labeled, hiddenIcons)
                }
            installed = installed || labeledInstalled
        }
        if (settings.isOn(FilterSwitch.HIDE_PLAY_POINTS_REMINDER)) {
            val cardInstalled =
                installFeature("Play Points card") {
                    val cards = requireNotNull(targets.headerCards) { "header cards unresolved" }
                    val hiddenIcons =
                        iconsLabeled(context, cards.titleIcons, RAW, setOf(PLAY_POINTS_CARD_TITLE))
                    installHeaderCards(classLoader, cards, hiddenIcons)
                }
            installed = installed || cardInstalled
        }
        if (settings.isOn(FilterSwitch.SUPPRESS_NOTIFICATION_BADGE)) {
            val badgeInstalled =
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
                    XposedBridge.hookMethod(
                        constructor,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (param.args.getOrNull(badgeIndex) == null) return
                                param.args[badgeIndex] = null
                                if (PatcherLog.verbose) {
                                    PatcherLog.info { "PlayStore: notification badge suppressed" }
                                }
                            }
                        },
                    )
                }
            installed = installed || badgeInstalled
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
        hiddenRoles: Set<String>,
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
        hiddenIcons: Set<Int>,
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
        hiddenIcons: Set<Int>,
    ) {
        val supplying = ThreadLocal<HeaderCardBuild?>()
        val outerStack = ThreadLocal<HeaderCardBuild?>()
        XposedBridge.hookMethod(
            targets.cardIconLoaderMethod.resolve(classLoader),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val build = supplying.get()
                    val iconId = param.args.getOrNull(1) as? Int
                    if (build != null && iconId != null && iconId in hiddenIcons) build.hidden = true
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
                    if (build != null && build.hidden) {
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
        require(matches.isNotEmpty()) { "no $iconType icon labeled $labels" }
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
        )

    private const val PLAY_POINTS_CARD_TITLE = "Looking for Play Points?"
    private const val STRING = "string"
    private const val DRAWABLE = "drawable"
    private const val RAW = "raw"
    private const val PRIVACY_ADVISOR = "PRIVACY_ADVISOR"
    private const val HELP_AND_FEEDBACK = "HELP_AND_FEEDBACK"
}
