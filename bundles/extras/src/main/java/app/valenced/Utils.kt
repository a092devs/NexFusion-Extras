@file:JvmName("Utils")

package app.valenced

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlin.system.exitProcess

fun reloadApp(context: Context? = null) {
    val app = context ?: runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Application
    }.getOrNull() ?: error("No Application context; cannot reload.")
    val intent = app.packageManager.getLaunchIntentForPackage(app.packageName)
        ?: error("No launch intent for ${app.packageName}; cannot reload.")
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    app.startActivity(intent)
    exitProcess(0)
}

@Suppress("UNUSED")
class Logger(@PublishedApi internal val namespace: String?) {
    @PublishedApi
    internal fun fmt(msg: String): String = if (namespace != null) "$namespace - $msg" else msg

    inline fun v(t: Throwable? = null, msg: () -> String) = Log.v(TAG, fmt(msg()), t)
    inline fun d(t: Throwable? = null, msg: () -> String) = Log.d(TAG, fmt(msg()), t)
    inline fun i(t: Throwable? = null, msg: () -> String) = Log.i(TAG, fmt(msg()), t)
    inline fun w(t: Throwable? = null, msg: () -> String) = Log.w(TAG, fmt(msg()), t)
    inline fun e(t: Throwable? = null, msg: () -> String) = Log.e(TAG, fmt(msg()), t)

    fun v(msg: String, t: Throwable? = null) = Log.v(TAG, fmt(msg), t)
    fun d(msg: String, t: Throwable? = null) = Log.d(TAG, fmt(msg), t)
    fun i(msg: String, t: Throwable? = null) = Log.i(TAG, fmt(msg), t)
    fun w(msg: String, t: Throwable? = null) = Log.w(TAG, fmt(msg), t)
    fun e(msg: String, t: Throwable? = null) = Log.e(TAG, fmt(msg), t)

    companion object {
        const val TAG = "ValencedAndroid"
    }
}

fun logger(namespace: String): Logger = Logger(namespace)
