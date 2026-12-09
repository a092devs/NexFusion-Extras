@file:JvmName("HostScopeKt")
@file:Suppress("UNUSED")

package app.valenced.xposed.api

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import app.valenced.bridge.ValencedBridge
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method

interface HostScope {
    val modulePath: String
    val appInfo: ApplicationInfo
    val classLoader: ClassLoader
    val bridge: ValencedBridge
    val dexFinder: DexFinder
    fun withAppContext(block: (Context) -> Unit)
    fun withAppActivity(block: (Activity) -> Unit)
}

fun HostScope.registerNativeMethod(
    name: String,
    handler: (args: List<Any?>) -> Any?,
) = bridge.registerMethod(name, handler)

fun HostScope.registerNativeAsyncMethod(
    name: String,
    handler: suspend (args: List<Any?>) -> Any?,
) = bridge.registerAsyncMethod(name, handler)

suspend fun HostScope.callJSMethod(name: String, args: List<Any?> = emptyList()): Any? =
    bridge.callJSMethod(name, args)

interface DexFinder {
    val classLoader: ClassLoader

    fun <R : Any, T> findValue(
        key: String,
        encode: (R) -> String,
        decode: (String) -> T,
        query: DexKitBridge.() -> R?,
    ): T?

    fun findClass(query: FindClass.() -> Unit): Class<*>? {
        val find = FindClass().apply(query)
        return findValue(
            "class:${find.hashKey()}",
            ClassData::descriptor,
            { DexClass(it).getInstance(classLoader) },
        ) { findClass(find).singleOrNull() }
    }

    fun findMethod(query: FindMethod.() -> Unit): Method? {
        val find = FindMethod().apply(query)
        return findValue(
            "method:${find.hashKey()}",
            MethodData::descriptor,
            { DexMethod(it).getMethodInstance(classLoader).apply { isAccessible = true } },
        ) { findMethod(find).singleOrNull() }
    }

    fun findField(query: FindField.() -> Unit): Field? {
        val find = FindField().apply(query)
        return findValue(
            "field:${find.hashKey()}",
            FieldData::descriptor,
            { DexField(it).getFieldInstance(classLoader).apply { isAccessible = true } },
        ) { findField(find).singleOrNull() }
    }

    fun findString(key: String, query: DexKitBridge.() -> String?): String? = findValue(key, { it }, { it }, query)
}
