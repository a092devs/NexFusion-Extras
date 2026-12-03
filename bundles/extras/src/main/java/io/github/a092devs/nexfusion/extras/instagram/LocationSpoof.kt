package io.github.a092devs.nexfusion.extras.instagram

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.instagram.download.InstagramDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Ported from somilkhan/Eclipse-2 (GPL-3.0).

internal object LocationSpoofController {
    @Volatile
    var isPatchEnabled: Boolean = false
        internal set

    fun currentLabel(context: Context): String {
        val current = LocationSettings.open(context).current
        return current?.title() ?: "Not set (tap to choose)"
    }

    fun showPicker(activity: Activity, dialog: InstagramDialog = InstagramDialog(null, null, null, null, null, null) {}) {
        val settings = LocationSettings.open(activity)
        val current = settings.current
        val recents = settings.recent
        val presets = DEFAULT_PRESETS

        val items = ArrayList<InstagramDialog.RichOption>()
        if (recents.isNotEmpty()) {
            for (preset in recents) {
                val active = current != null && LocationSettings.distanceMeters(current.lat, current.lng, preset.lat, preset.lng) <= 75.0
                items += InstagramDialog.RichOption(
                    label = if (active) "✓ ${preset.title()}" else preset.title(),
                    subtitle = LocationSettings.coords(preset.lat, preset.lng),
                    accent = active,
                ) {
                    settings.select(preset)
                    Toast.makeText(activity, "Fake location set: ${preset.title()}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        for (preset in presets) {
            if (recents.any { LocationSettings.distanceMeters(it.lat, it.lng, preset.lat, preset.lng) <= 75.0 }) {
                continue
            }
            val active = current != null && LocationSettings.distanceMeters(current.lat, current.lng, preset.lat, preset.lng) <= 75.0
            items += InstagramDialog.RichOption(
                label = if (active) "✓ ${preset.title()}" else preset.title(),
                subtitle = LocationSettings.coords(preset.lat, preset.lng),
                accent = active,
            ) {
                settings.select(preset)
                Toast.makeText(activity, "Fake location set: ${preset.title()}", Toast.LENGTH_SHORT).show()
            }
        }

        val customItems = listOf(
            InstagramDialog.RichOption(
                label = "Enter coordinates",
                subtitle = current?.let { LocationSettings.coords(it.lat, it.lng) } ?: "e.g. 35.6762, 139.6503",
                accent = true,
            ) {
                showCoordinatePrompt(activity, settings)
            },
            InstagramDialog.RichOption(
                label = "Clear fake location",
                subtitle = "Use device location until a new place is chosen",
            ) {
                settings.clear()
                Toast.makeText(activity, "Fake location cleared", Toast.LENGTH_SHORT).show()
            },
        )

        dialog.showRich(
            activity = activity,
            titleText = "NexFusion • Fake location",
            subtitleText = current?.let { "Active: ${it.title()} (${LocationSettings.coords(it.lat, it.lng)})" }
                ?: "Choose a preset or enter coordinates",
            sections = listOf(
                InstagramDialog.RichSection("Locations", items),
                InstagramDialog.RichSection("Custom", customItems),
            ),
        )
    }

    private fun showCoordinatePrompt(activity: Activity, settings: LocationSettings) {
        val input = EditText(activity).apply {
            hint = "35.6762, 139.6503"
            inputType = InputType.TYPE_CLASS_TEXT
            settings.current?.let { setText(LocationSettings.coords(it.lat, it.lng)) }
        }
        AlertDialog.Builder(activity)
            .setTitle("Enter coordinates (lat, lng)")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val parsed = LocationSettings.parseCoordinates(input.text?.toString())
                if (parsed == null) {
                    Toast.makeText(activity, "Invalid coordinates. Use: lat, lng", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val preset = LocationSettings.Preset(parsed[0], parsed[1], "")
                settings.select(preset)
                Toast.makeText(activity, "Fake location set: ${preset.title()}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private val DEFAULT_PRESETS = listOf(
        LocationSettings.Preset(35.6762, 139.6503, "Tokyo, Japan"),
        LocationSettings.Preset(40.7128, -74.0060, "New York, USA"),
        LocationSettings.Preset(51.5074, -0.1278, "London, UK"),
        LocationSettings.Preset(48.8566, 2.3522, "Paris, France"),
        LocationSettings.Preset(25.2048, 55.2708, "Dubai, UAE"),
        LocationSettings.Preset(1.3521, 103.8198, "Singapore"),
        LocationSettings.Preset(37.5665, 126.9780, "Seoul, South Korea"),
        LocationSettings.Preset(-33.8688, 151.2093, "Sydney, Australia"),
    )
}

internal class LocationSettings private constructor(private val prefs: SharedPreferences) {
    data class Preset(val lat: Double, val lng: Double, val label: String) {
        fun title(): String = label.ifEmpty { coords(lat, lng) }
    }

    val current: Preset?
        get() {
            val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull() ?: return null
            val lng = prefs.getString(KEY_LNG, null)?.toDoubleOrNull() ?: return null
            if (!valid(lat, lng)) return null
            return Preset(lat, lng, prefs.getString(KEY_LABEL, "") ?: "")
        }

    val recent: List<Preset>
        get() = parse(prefs.getString(KEY_RECENT, null))

    fun select(preset: Preset) {
        if (!valid(preset.lat, preset.lng)) return
        val updated = remember(recent, preset)
        prefs.edit()
            .putString(KEY_LAT, preset.lat.toString())
            .putString(KEY_LNG, preset.lng.toString())
            .putString(KEY_LABEL, preset.label)
            .putString(KEY_RECENT, serialize(updated))
            .apply()
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_LAT)
            .remove(KEY_LNG)
            .remove(KEY_LABEL)
            .apply()
    }

    companion object {
        private const val PREF_FILE = "nexfusion_ig_location"
        private const val KEY_LAT = "spoof_lat"
        private const val KEY_LNG = "spoof_lng"
        private const val KEY_LABEL = "spoof_label"
        private const val KEY_RECENT = "spoof_recent"
        private const val MAX_RECENT = 6
        private const val SAME_PLACE_METERS = 75.0
        private val COORD_REGEX = Regex("^\\s*(-?\\d{1,2}(?:\\.\\d+)?)\\s*[,; ]\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*$")

        fun open(context: Context): LocationSettings =
            LocationSettings(context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE))

        fun valid(lat: Double, lng: Double): Boolean =
            !lat.isNaN() && !lng.isNaN() && lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

        fun coords(lat: Double, lng: Double): String = String.format(Locale.US, "%.5f, %.5f", lat, lng)

        fun parseCoordinates(text: String?): DoubleArray? {
            if (text == null) return null
            val m = COORD_REGEX.matchEntire(text) ?: return null
            val lat = m.groupValues[1].toDoubleOrNull() ?: return null
            val lng = m.groupValues[2].toDoubleOrNull() ?: return null
            return if (valid(lat, lng)) doubleArrayOf(lat, lng) else null
        }

        fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
            return 2 * r * asin(min(1.0, sqrt(a)))
        }

        fun jitter(lat: Double, lng: Double, r1: Double, r2: Double): DoubleArray {
            val meters = 5.0 + r1 * 15.0
            val angle = r2 * 2.0 * Math.PI
            val dLat = (meters * cos(angle)) / 111_320.0
            val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
            val dLng = (meters * sin(angle)) / (111_320.0 * cosLat)
            return doubleArrayOf(lat + dLat, lng + dLng)
        }

        private fun parse(json: String?): List<Preset> {
            if (json.isNullOrEmpty()) return emptyList()
            val out = ArrayList<Preset>()
            runCatching {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    if (out.size >= MAX_RECENT) break
                    val o = arr.getJSONObject(i)
                    val lat = o.getDouble("lat")
                    val lng = o.getDouble("lng")
                    if (valid(lat, lng)) out += Preset(lat, lng, o.optString("label", ""))
                }
            }
            return out
        }

        private fun serialize(presets: List<Preset>): String {
            val arr = JSONArray()
            for (p in presets) {
                arr.put(JSONObject().put("lat", p.lat).put("lng", p.lng).put("label", p.label))
            }
            return arr.toString()
        }

        private fun remember(recent: List<Preset>, picked: Preset): List<Preset> {
            val out = ArrayList<Preset>()
            out += picked
            for (p in recent) {
                if (out.size >= MAX_RECENT) break
                if (distanceMeters(p.lat, p.lng, picked.lat, picked.lng) > SAME_PLACE_METERS) out += p
            }
            return out
        }
    }
}

private object LocationSpoofHook {
    private const val MARK = "nf_spoofed"
    private val random = Random()

    @Volatile
    private var hooked = false

    fun install() {
        if (hooked) return
        synchronized(this) {
            if (hooked) return
            hooked = true
            hookUnparcel()
            hookGetters()
            hookManager()
            hookPermissions()
        }
    }

    private fun activePreset(): LocationSettings.Preset? {
        val app = runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? android.app.Application
        }.getOrNull() ?: return null
        return LocationSettings.open(app).current
    }

    private fun hookUnparcel() {
        val create = Location.CREATOR.javaClass.getDeclaredMethod("createFromParcel", Parcel::class.java)
        XposedBridge.hookMethod(create, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val target = activePreset() ?: return
                val loc = param.result as? Location ?: return
                apply(loc, target)
            }
        })
    }

    private fun hookGetters() {
        val lazy = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val target = activePreset() ?: return
                val loc = param.thisObject as? Location ?: return
                if (isDeviceFix(loc) && !isSpoofed(loc)) apply(loc, target)
            }
        }
        XposedBridge.hookMethod(Location::class.java.getDeclaredMethod("getLatitude"), lazy)
        XposedBridge.hookMethod(Location::class.java.getDeclaredMethod("getLongitude"), lazy)

        val mockFalse = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (activePreset() != null) param.result = false
            }
        }
        XposedBridge.hookMethod(Location::class.java.getDeclaredMethod("isFromMockProvider"), mockFalse)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { XposedBridge.hookMethod(Location::class.java.getDeclaredMethod("isMock"), mockFalse) }
        }
    }

    private fun hookManager() {
        for (m in LocationManager::class.java.declaredMethods) {
            when (m.name) {
                "getLastKnownLocation", "getLastLocation" -> XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val target = activePreset() ?: return
                        if (param.throwable is SecurityException || param.result == null) {
                            param.result = fakeLocation(LocationManager.GPS_PROVIDER, target)
                        }
                    }
                })

                "requestLocationUpdates", "requestSingleUpdate" -> XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val target = activePreset() ?: return
                        if (param.throwable is SecurityException) param.result = null
                        val listener = param.args?.firstOrNull { it is LocationListener } as? LocationListener ?: return
                        runCatching { listener.onLocationChanged(fakeLocation(LocationManager.GPS_PROVIDER, target)) }
                    }
                })

                "getCurrentLocation" -> XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    @Suppress("UNCHECKED_CAST")
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val target = activePreset() ?: return
                        val args = param.args ?: return
                        val executor = args.firstOrNull { it is Executor } as? Executor ?: return
                        val consumer = args.firstOrNull { it is Consumer<*> } as? Consumer<Location> ?: return
                        val fix = fakeLocation(LocationManager.GPS_PROVIDER, target)
                        executor.execute { consumer.accept(fix) }
                        param.result = null
                    }
                })

                "isProviderEnabled", "isLocationEnabled", "isLocationEnabledForUser" -> XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (activePreset() != null && m.returnType == Boolean::class.javaPrimitiveType) {
                            param.result = true
                        }
                    }
                })
            }
        }
    }

    private fun hookPermissions() {
        runCatching {
            val impl = Class.forName("android.app.ContextImpl")
            val grant = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (activePreset() == null) return
                    val args = param.args ?: return
                    val perm = args.firstOrNull() as? String ?: return
                    if (perm != Manifest.permission.ACCESS_FINE_LOCATION &&
                        perm != Manifest.permission.ACCESS_COARSE_LOCATION
                    ) {
                        return
                    }
                    if (args.size >= 3 && args[2] is Int && args[2] as Int != Process.myUid()) return
                    param.result = PackageManager.PERMISSION_GRANTED
                }
            }
            for (m in impl.declaredMethods) {
                if ((m.name == "checkPermission" || m.name == "checkSelfPermission" || m.name == "checkCallingOrSelfPermission") &&
                    m.returnType == Int::class.javaPrimitiveType
                ) {
                    XposedBridge.hookMethod(m, grant)
                }
            }
        }
    }

    private fun isDeviceFix(loc: Location): Boolean {
        val p = loc.provider ?: return false
        return p == LocationManager.GPS_PROVIDER ||
            p == LocationManager.NETWORK_PROVIDER ||
            p == LocationManager.PASSIVE_PROVIDER ||
            p == "fused"
    }

    private fun isSpoofed(loc: Location): Boolean = loc.extras?.getBoolean(MARK, false) == true

    private fun apply(loc: Location, target: LocationSettings.Preset) {
        val p = LocationSettings.jitter(target.lat, target.lng, random.nextDouble(), random.nextDouble())
        loc.latitude = p[0]
        loc.longitude = p[1]
        loc.accuracy = 6f + random.nextFloat() * 10f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { Location::class.java.getMethod("setMock", Boolean::class.javaPrimitiveType).invoke(loc, false) }
        }
        val extras = loc.extras?.let { Bundle(it) } ?: Bundle()
        extras.remove("mockLocation")
        extras.putBoolean(MARK, true)
        loc.extras = extras
    }

    private fun fakeLocation(provider: String, target: LocationSettings.Preset): Location =
        Location(provider).apply {
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            altitude = 40.0 + random.nextDouble() * 20.0
            apply(this, target)
        }
}

val SpoofLocation = igPatch(
    name = "Fake location",
    description = "Spoofs your GPS location inside Instagram. Configure the active location from the NexFusion menu.",
    use = false,
) {
    LocationSpoofController.isPatchEnabled = true
    NexFusionInstagramSettings.registerAction(
        title = "Fake location",
        subtitleProvider = { ctx -> LocationSpoofController.currentLabel(ctx) },
        onClick = { act, dlg -> LocationSpoofController.showPicker(act, dlg) },
    )
    runCatching {
        LocationSpoofHook.install()
        PatcherLog.info { "NexFusion Instagram: SpoofLocation hooked" }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: SpoofLocation hook skipped" } }
}
