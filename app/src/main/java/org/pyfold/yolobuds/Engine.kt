package org.pyfold.yolobuds

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

/** Everything the app does by itself: noise mode by what is playing, volume ceiling, listening time, warnings. All of it stays on the phone. */
object Engine {
    private lateinit var app: Context
    private lateinit var audio: AudioManager
    val playing = MutableStateFlow(false)
    private var switching: Job? = null
    private var last: Int? = null
    private var warned = false

    fun start(context: Context) {
        app = context.applicationContext
        audio = app.getSystemService(AudioManager::class.java)
        audio.registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = look(configs)
        }, Handler(Looper.getMainLooper()))
        look(audio.activePlaybackConfigurations)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = hold()
        }, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED)
        Ear.scope.launch {
            Ear.state.distinctUntilChangedBy { it.link }.collect {
                if (it.ready && !it.demo) {
                    last = null
                    warned = false
                    if (Prefs.startVolume > 0) { delay(1200); volume(Prefs.startVolume) }
                    hold()
                    react()
                }
            }
        }
        Ear.scope.launch { Ear.state.collect(::battery) }
        Ear.scope.launch {
            while (true) {
                delay(60_000)
                if (playing.value && onBuds()) addMinute()
            }
        }
    }

    private fun look(configs: List<AudioPlaybackConfiguration>) {
        playing.value = configs.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == AudioAttributes.USAGE_GAME }
        react()
    }

    fun calling() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    /** A short wait keeps the gap between two songs from flipping the mode. */
    fun react() {
        if (!Prefs.smart || !Ear.state.value.ready || Ear.state.value.demo) return
        switching?.cancel()
        switching = Ear.scope.launch {
            delay(if (playing.value) 400 else 2500)
            val want = if (calling() && Prefs.onCall >= 0) Prefs.onCall else if (playing.value || calling()) Prefs.onPlay else Prefs.onPause
            if (want < 0 || want == last) return@launch
            last = want
            coded<Mode>(want)?.let { if (it != Ear.state.value.mode) Ear.mode(it) }
        }
    }

    private fun onBuds() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }

    fun volume(): Int = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()

    fun volume(percent: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent / 100f).roundToInt().coerceIn(0, max), 0) }
    }

    private fun hold() {
        if (Prefs.limit > 0 && Ear.state.value.ready && !Ear.state.value.demo && onBuds() && volume() > Prefs.limit) {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, max * Prefs.limit / 100, 0) }
        }
    }

    fun press(key: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private fun addMinute() {
        val o = runCatching { JSONObject(Prefs.listened) }.getOrDefault(JSONObject())
        val today = LocalDate.now()
        o.put(today.toString(), o.optInt(today.toString()) + 1)
        val old = today.minusDays(30).toString()
        o.keys().asSequence().toList().filter { it < old }.forEach { o.remove(it) }
        Prefs.listened = o.toString()
    }

    /** Minutes of the last seven days, today last. */
    fun week(): List<Pair<LocalDate, Int>> {
        val o = runCatching { JSONObject(Prefs.listened) }.getOrDefault(JSONObject())
        return (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()) }.map { it to o.optInt(it.toString()) }
    }

    private fun battery(s: Buds) {
        if (!s.ready || s.demo) return
        val level = s.lowest ?: return
        val charging = listOfNotNull(s.left, s.right).all { it.charging }
        if (Prefs.lowAt > 0 && !charging && level <= Prefs.lowAt) {
            if (!warned) { warned = true; Note.low(app, level) }
        } else if (charging || level > Prefs.lowAt + 5) warned = false
        val a = runCatching { JSONArray(Prefs.samples) }.getOrDefault(JSONArray())
        val now = SystemClock.elapsedRealtime() / 60_000
        val before = a.optJSONArray(a.length() - 1)?.ints()
        if (before != null && before[1] == level) return
        // charged or rebooted since: the old slope says nothing any more
        val next = if (charging || (before != null && (level > before[1] || now < before[0]))) JSONArray() else a
        next.put(JSONArray(listOf(now.toInt(), level)))
        while (next.length() > 40) next.remove(0)
        Prefs.samples = next.toString()
    }

    /** Minutes left at the speed of this discharge; null until enough of it has been seen. */
    fun forecast(level: Int?): Int? {
        val a = runCatching { JSONArray(Prefs.samples) }.getOrNull() ?: return null
        if (a.length() < 2 || level == null) return null
        val from = a.getJSONArray(0).ints()
        val to = a.getJSONArray(a.length() - 1).ints()
        val drop = from[1] - to[1]
        val time = to[0] - from[0]
        if (drop < 5 || time < 15) return null
        return (level * time / drop).coerceAtMost(12 * 60)
    }
}
