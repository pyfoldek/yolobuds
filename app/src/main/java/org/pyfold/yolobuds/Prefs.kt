package org.pyfold.yolobuds

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A setting that lives in the file and redraws the screen when it changes. */
private class Kept<T>(private val key: String, private val default: T) : ReadWriteProperty<Any?, T> {
    private var ready = false
    private var value by mutableStateOf(default)

    @Suppress("UNCHECKED_CAST")
    override fun getValue(thisRef: Any?, property: KProperty<*>): T {
        if (!ready) {
            value = (Prefs.file.all[key] ?: default) as T
            ready = true
        }
        return value
    }

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        ready = true
        this.value = value
        Prefs.file.edit {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Float -> putFloat(key, value)
                is Long -> putLong(key, value)
                is String -> putString(key, value)
            }
        }
    }
}

object Prefs {
    lateinit var file: SharedPreferences
    fun start(c: Context) { file = c.getSharedPreferences("yolobuds", Context.MODE_PRIVATE) }

    var address by Kept("address", "")

    // look
    var theme by Kept("theme", 0)
    var seed by Kept("seed", 0xFF6750A4.toInt())
    var system by Kept("system", false)
    var black by Kept("black", false)
    var corners by Kept("corners", 1f)
    var density by Kept("density", 1f)
    var ownPhoto by Kept("ownPhoto", false)
    var buzz by Kept("buzz", true)

    // work
    var background by Kept("background", true)
    var smart by Kept("smart", false)
    var onPlay by Kept("onPlay", Mode.Anc.code)
    var onPause by Kept("onPause", Mode.Clear.code)
    var onCall by Kept("onCall", -1)
    var limit by Kept("limit", 0)
    var startVolume by Kept("startVolume", 0)
    var lowAt by Kept("lowAt", 20)
    var tellLost by Kept("tellLost", false)

    // memory
    var listened by Kept("listened", "{}")
    var samples by Kept("samples", "[]")
    private var scenesText by Kept("scenes", "")
    private var curvesText by Kept("curves", "[]")

    var scenes: List<Scene>
        get() = if (scenesText.isEmpty()) Scene.builtIn else runCatching { JSONArray(scenesText).objects().map(Scene::read) }.getOrDefault(Scene.builtIn)
        set(v) { scenesText = JSONArray(v.map { it.write() }).toString() }

    var curves: List<Curve>
        get() = runCatching { JSONArray(curvesText).objects().map { Curve(it.getString("name"), it.getJSONArray("levels").ints()) } }.getOrDefault(emptyList())
        set(v) { curvesText = JSONArray(v.map { JSONObject().put("name", it.name).put("levels", JSONArray(it.levels)) }).toString() }
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
fun JSONArray.ints() = List(length()) { getInt(it) }

data class Curve(val name: String, val levels: List<Int>) {
    companion object {
        val builtIn = listOf(
            Curve("Ровно", List(10) { 0 }),
            Curve("Глубокий бас", listOf(6, 5, 3, 1, 0, 0, 0, 0, 0, 0)),
            Curve("Улыбка", listOf(4, 3, 1, 0, -1, -1, 0, 2, 3, 4)),
            Curve("Подкаст", listOf(-4, -3, -1, 1, 3, 4, 3, 1, -1, -2)),
            Curve("Ясность", listOf(-1, -1, 0, 0, 1, 2, 4, 4, 3, 2)),
            Curve("Ночь", listOf(-3, -2, 0, 1, 1, 0, -1, -2, -3, -4)),
        )
    }
}

/** One press sets the noise mode, the sound and the volume together. */
data class Scene(
    val name: String,
    val icon: Int,
    val mode: Mode,
    val depth: Depth? = null,
    val air: Air? = null,
    val sound: Sound? = null,
    val curve: List<Int>? = null,
    val volume: Int = 0,
) {
    fun apply() {
        val s = Ear.state.value
        if (!s.ready) return
        Ear.mode(mode)
        if (mode == Mode.Anc && depth != null && s.has(Proto.STRENGTH)) Ear.depth(depth)
        if (mode == Mode.Clear && air != null && s.has(Proto.STRENGTH)) Ear.air(air)
        if (curve != null && s.has(Proto.CURVE)) Ear.curve(curve) else if (sound != null && s.has(Proto.PRESET)) Ear.sound(sound)
        if (volume > 0 && !s.demo) Engine.volume(volume)
    }

    fun write(): JSONObject = JSONObject().put("name", name).put("icon", icon).put("mode", mode.code).put("volume", volume)
        .putOpt("depth", depth?.code).putOpt("air", air?.code).putOpt("sound", sound?.code).putOpt("curve", curve?.let { JSONArray(it) })

    companion object {
        val icons = listOf(R.drawable.ic_train, R.drawable.ic_work, R.drawable.ic_park, R.drawable.ic_self_improvement, R.drawable.ic_headphones, R.drawable.ic_bolt)

        fun read(o: JSONObject) = Scene(
            o.getString("name"), o.optInt("icon"), coded<Mode>(o.optInt("mode")) ?: Mode.Off,
            coded<Depth>(o.optInt("depth", -1)), coded<Air>(o.optInt("air", -1)), coded<Sound>(o.optInt("sound", -1)),
            o.optJSONArray("curve")?.ints()?.takeIf { it.size == Proto.bands.size }, o.optInt("volume"),
        )

        fun from(name: String, icon: Int, s: Buds, volume: Int) =
            Scene(name, icon, s.mode ?: Mode.Off, s.depth, s.air, s.sound, s.curve.takeIf { s.sound == Sound.Own }, volume)

        val builtIn = listOf(
            Scene("Метро", 0, Mode.Anc, Depth.Deep, sound = Sound.Bass),
            Scene("Работа", 1, Mode.Anc, Depth.Light, sound = Sound.Standard),
            Scene("Улица", 2, Mode.Clear, air = Air.Around, sound = Sound.Standard),
            Scene("Разговор", 3, Mode.Clear, air = Air.Voice, sound = Sound.Voice),
        )
    }
}
