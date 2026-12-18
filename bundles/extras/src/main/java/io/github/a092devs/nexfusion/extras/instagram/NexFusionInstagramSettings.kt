package io.github.a092devs.nexfusion.extras.instagram

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.instagram.download.InstagramDialog
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dynamic in-app NexFusion settings menu for Instagram, opened by long-pressing the Home tab.
 * Patches register their own actions or runtime toggles here without hardcoding a static list.
 */
internal object NexFusionInstagramSettings {
    private const val PREF_FILE = "nexfusion_ig_runtime_toggles"

    data class ActionEntry(
        val title: String,
        val subtitleProvider: (Context) -> String?,
        val onClick: (Activity, InstagramDialog) -> Unit,
    )

    data class ToggleEntry(
        val key: String,
        val title: String,
        val description: String,
    )

    private val actions = CopyOnWriteArrayList<ActionEntry>()
    private val toggles = CopyOnWriteArrayList<ToggleEntry>()
    private val homeHookInstalled = AtomicBoolean(false)

    @Volatile
    private var appRef: Application? = null

    @Volatile
    private var cachedFeedTabId: Int = 0

    @Volatile
    private var cachedSearchTabId: Int = 0

    @Volatile
    private var searchLongPressHandler: ((Activity) -> Unit)? = null

    fun registerSearchLongPress(handler: (Activity) -> Unit) {
        searchLongPressHandler = handler
    }

    fun ensureHomeLongPressHook(context: Context? = null) {
        if (context != null && appRef == null) {
            appRef = context as? Application ?: context.applicationContext as? Application
        }
        if (!homeHookInstalled.compareAndSet(false, true)) return

        runCatching {
            val onResume = Activity::class.java.getDeclaredMethod("onResume").apply { isAccessible = true }
            XposedBridge.hookMethod(
                onResume,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (appRef == null) appRef = activity.application
                        if (activity.javaClass.name.contains("MainTabActivity")) {
                            val decor = activity.window?.decorView ?: return
                            decor.post { attachTabLongPresses(activity) }
                            decor.postDelayed({ attachTabLongPresses(activity) }, 600L)
                        }
                    }
                },
            )
        }

        // Intercept both View.performLongClick() and View.performLongClick(float, float)
        // so Instagram's ProxyFrameLayout or touch handlers cannot bypass our tab long-presses.
        val longClickHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val id = view.id
                if (id == View.NO_ID) return
                val pkg = view.context?.packageName ?: return
                if (cachedFeedTabId == 0) {
                    cachedFeedTabId = view.resources.getIdentifier("feed_tab", "id", pkg)
                }
                if (cachedSearchTabId == 0) {
                    cachedSearchTabId = view.resources.getIdentifier("search_tab", "id", pkg)
                }
                if (id == cachedFeedTabId) {
                    val act = activityOf(view.context) ?: return
                    show(act)
                    param.result = true
                } else if (id == cachedSearchTabId && searchLongPressHandler != null) {
                    val act = activityOf(view.context) ?: return
                    searchLongPressHandler?.invoke(act)
                    param.result = true
                }
            }
        }
        runCatching {
            XposedBridge.hookMethod(View::class.java.getDeclaredMethod("performLongClick"), longClickHook)
        }
        runCatching {
            XposedBridge.hookMethod(
                View::class.java.getDeclaredMethod(
                    "performLongClick",
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                ),
                longClickHook,
            )
        }
        // Preserve our OnLongClickListener if Instagram's tab setup calls setOnLongClickListener later.
        runCatching {
            val setLongClick = View::class.java.getDeclaredMethod(
                "setOnLongClickListener",
                View.OnLongClickListener::class.java,
            )
            XposedBridge.hookMethod(
                setLongClick,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val id = view.id
                        if (id == View.NO_ID) return
                        val pkg = view.context?.packageName ?: return
                        if (cachedFeedTabId == 0) {
                            cachedFeedTabId = view.resources.getIdentifier("feed_tab", "id", pkg)
                        }
                        if (cachedSearchTabId == 0) {
                            cachedSearchTabId = view.resources.getIdentifier("search_tab", "id", pkg)
                        }
                        if (id == cachedFeedTabId && param.args[0] !is HomeLongClickListener) {
                            val act = activityOf(view.context) ?: return
                            param.args[0] = HomeLongClickListener(act)
                        } else if (id == cachedSearchTabId &&
                            searchLongPressHandler != null &&
                            param.args[0] !is SearchLongClickListener
                        ) {
                            val act = activityOf(view.context) ?: return
                            param.args[0] = SearchLongClickListener(act)
                        }
                    }
                },
            )
        }
        PatcherLog.info { "NexFusion Instagram: tab long-press hooks installed" }
    }

    private fun activityOf(context: Context?): Activity? {
        var at = context
        for (depth in 0 until 10) {
            if (at == null) break
            if (at is Activity) return at
            if (at !is android.content.ContextWrapper) break
            at = at.baseContext
        }
        return null
    }

    fun registerAction(title: String, subtitleProvider: (Context) -> String?, onClick: (Activity, InstagramDialog) -> Unit) {
        if (actions.none { it.title == title }) {
            actions += ActionEntry(title, subtitleProvider, onClick)
        }
    }

    fun patchKey(name: String): String =
        name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

    fun registerToggle(key: String, title: String, description: String) {
        if (toggles.none { it.key == key || it.title.equals(title, ignoreCase = true) }) {
            toggles += ToggleEntry(key, title, description)
        }
    }

    fun isToggleEnabled(key: String, context: Context? = appRef): Boolean {
        val ctx = context ?: runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
        }.getOrNull() ?: return false
        return prefs(ctx).getBoolean(key, false)
    }

    private fun setToggleEnabled(context: Context, key: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(key, enabled).apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    private class HomeLongClickListener(private val activity: Activity) : View.OnLongClickListener {
        override fun onLongClick(v: View?): Boolean {
            show(activity)
            return true
        }
    }

    private class SearchLongClickListener(private val activity: Activity) : View.OnLongClickListener {
        override fun onLongClick(v: View?): Boolean {
            val handler = searchLongPressHandler ?: return false
            handler(activity)
            return true
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun attachTabLongPresses(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        val feedTabId = activity.resources.getIdentifier("feed_tab", "id", activity.packageName)
        if (feedTabId != 0) cachedFeedTabId = feedTabId
        val homeTab = (if (feedTabId != 0) decor.findViewById<View>(feedTabId) else null)
            ?: findTabByDescription(decor, "Home")
        if (homeTab != null) {
            homeTab.isLongClickable = true
            homeTab.setOnLongClickListener(HomeLongClickListener(activity))
        }

        if (searchLongPressHandler != null) {
            val searchTabId = activity.resources.getIdentifier("search_tab", "id", activity.packageName)
            if (searchTabId != 0) cachedSearchTabId = searchTabId
            val searchTab = (if (searchTabId != 0) decor.findViewById<View>(searchTabId) else null)
                ?: findTabByDescription(decor, "Search and explore")
                ?: findTabByDescription(decor, "Search")
            if (searchTab != null) {
                searchTab.isLongClickable = true
                searchTab.setOnLongClickListener(SearchLongClickListener(activity))
            }
        }
    }

    private fun findTabByDescription(view: View, label: String): View? {
        val desc = view.contentDescription?.toString()?.trim()
        if (view.isClickable && desc != null && desc.equals(label, ignoreCase = true)) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTabByDescription(view.getChildAt(i), label)?.let { return it }
            }
        }
        return null
    }

    fun show(activity: Activity, dialog: InstagramDialog = InstagramDialog(null, null, null, null, null, null) {}) {
        val sections = ArrayList<InstagramDialog.RichSection>()

        if (actions.isNotEmpty()) {
            val actionItems = actions
                .sortedBy { it.title.lowercase() }
                .map { action ->
                    InstagramDialog.RichOption(
                        label = action.title,
                        subtitle = action.subtitleProvider(activity),
                        accent = true,
                    ) {
                        action.onClick(activity, dialog)
                    }
                }
            sections += InstagramDialog.RichSection("Quick Actions", actionItems)
        }

        if (toggles.isNotEmpty()) {
            val toggleItems = toggles
                .sortedBy { it.title.lowercase() }
                .map { toggle ->
                    InstagramDialog.RichOption(
                        label = toggle.title,
                        subtitle = toggle.description,
                        checked = isToggleEnabled(toggle.key, activity),
                        onCheckedChange = { next ->
                            setToggleEnabled(activity, toggle.key, next)
                        },
                    )
                }
            sections += InstagramDialog.RichSection("Active Patch Toggles", toggleItems)
        }

        if (sections.isEmpty()) {
            sections += InstagramDialog.RichSection(
                "Status",
                listOf(
                    InstagramDialog.RichOption(
                        label = "No configurable patches active",
                        subtitle = "Enable Instagram patches in NexFusion Manager to manage them here.",
                    ) {},
                ),
            )
        }

        dialog.showRich(
            activity = activity,
            titleText = "NexFusion • Instagram Settings",
            subtitleText = "Long-press Home anytime to open • Long-press Search for Dev Options",
            sections = sections,
        )
    }
}
