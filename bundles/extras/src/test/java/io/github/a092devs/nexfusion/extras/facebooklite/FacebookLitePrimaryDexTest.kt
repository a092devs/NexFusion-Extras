package io.github.a092devs.nexfusion.extras.facebooklite

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.lang.reflect.Modifier

/**
 * Checks the primary-dex side of the Facebook Lite (544.0.0.11.106) runtime port against the APK.
 *
 * The real code of the app is in the compressed superpack dex (store-0.dex.spo), which DexKit does
 * not read; the primary classes.dex only holds the shell and the superpack class loader X.083 that
 * the port watches for X.155 / X.0eI / MainActivity. That loader's shape is what this test pins.
 */
class FacebookLitePrimaryDexTest {
    private val apk: File? = System.getenv("FBLITE_APK")?.let(::File)?.takeIf { it.isFile }
        ?: File("binaries").listFiles()
            ?.filter { it.name.startsWith("com.facebook.lite") }
            ?.maxByOrNull { it.name }

    private fun <T> withBridge(file: File, block: (DexKitBridge) -> T): T {
        try {
            System.loadLibrary("dexkit")
        } catch (_: UnsatisfiedLinkError) {
            System.loadLibrary("libdexkit")
        }
        return DexKitBridge.create(file.absolutePath).use(block)
    }

    @Test
    fun `primary dex contains the X_083 superpack loader the port watches`() {
        val file = apk
        // Report as skipped (not passed) when the APK is not in binaries/ or FBLITE_APK.
        assumeTrue(file != null, "No com.facebook.lite APK in binaries/ or FBLITE_APK; skipping primary-dex check")
        withBridge(file!!) { bridge ->
            // DexKit's className takes the dotted name (X.083), not the dex descriptor.
            val matches = bridge.findClass { matcher { className("X.083") } }
            check(matches.size == 1) { "expected one X.083, got ${matches.size}" }
            val loader = matches.single()
            val fields = loader.fields.associateBy { it.name }
            val methods = loader.methods

            // Static instance, dex array and parent-hijack field used by the app; the port only
            // relies on the class existing and on its loadClass/findClass/A02 entry points.
            assertTrue(fields["A08"]?.let { Modifier.isStatic(it.modifiers) } == true, "static A08 instance")
            assertTrue(fields.containsKey("A01"), "dex array A01")
            assertTrue(fields.containsKey("A03"), "target class loader A03")
            assertTrue(fields.containsKey("A0C"), "ClassLoader.parent field A0C")

            assertTrue(
                methods.any { it.methodName == "loadClass" && it.paramCount == 2 },
                "loadClass(String, boolean)",
            )
            assertTrue(
                methods.any { it.methodName == "findClass" && it.paramCount == 1 },
                "findClass(String)",
            )
            assertTrue(
                methods.any {
                    it.methodName == "A02" && it.paramCount == 3 && Modifier.isStatic(it.modifiers)
                },
                "static A02(DexFile, ClassLoader, String)",
            )
        }
    }
}
