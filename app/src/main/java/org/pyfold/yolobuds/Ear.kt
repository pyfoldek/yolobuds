package org.pyfold.yolobuds

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.security.SecureRandom
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The line to the earbuds. The rest of the app reads [state] and calls the functions below. */
@SuppressLint("MissingPermission", "StaticFieldLeak")
object Ear {
    private val service: UUID = UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val state = MutableStateFlow(Buds())
    val refused = MutableStateFlow(0)
    val log = MutableStateFlow(emptyList<String>())
    private lateinit var app: Context
    private var job: Job? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var out = Channel<ByteArray>(Channel.UNLIMITED)
    private val number = AtomicInteger()
    private val waiting = ConcurrentHashMap<Int, ByteArray>()

    fun start(context: Context) { app = context.applicationContext }

    private fun note(line: String) = log.update { (it + "${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"))} $line").takeLast(400) }

    fun allowed() = Build.VERSION.SDK_INT < 31 || app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private val adapter get() = app.getSystemService(BluetoothManager::class.java)?.adapter

    fun paired(): List<BluetoothDevice> = if (!allowed()) emptyList() else runCatching { adapter?.bondedDevices?.toList() }.getOrNull().orEmpty()

    /** The chosen device, else what is called like the right model, else a relative of it. */
    fun pick(): BluetoothDevice? {
        val all = paired()
        fun named(what: String) = all.firstOrNull { runCatching { it.name }.getOrNull()?.contains(what, true) == true }
        return all.firstOrNull { it.address == Prefs.address } ?: named("Redmi Buds 5") ?: named("Redmi Buds")
    }

    fun demo() {
        close()
        state.value = Buds(
            Link.Ready, demo = true, left = Cell(86, false), right = Cell(82, false), case = Cell(64, true),
            mode = Mode.Anc, depth = Depth.Balanced, air = Air.Plain, adaptive = false, sound = Sound.Own,
            curve = listOf(4, 3, 1, 0, -1, 0, 1, 2, 3, 2),
            taps = mapOf(Touch.Double to (1 to 1), Touch.Triple to (2 to 3), Touch.Hold to (6 to 6)),
            cycles = 7 to 7, wear = true, answer = false, dual = true, spatial = false, firmware = "1.0.0.0", place = 12,
        )
    }

    fun close() {
        job?.cancel()
        job = null
        runCatching { socket?.close() }
        socket = null
        state.value = Buds(Link.Away, state.value.name)
    }

    /** Opens the line unless it is open. Tries again a few times: right after pairing the earbuds are not ready yet. */
    fun connect(tries: Int = 2) {
        if (job?.isActive == true || (state.value.demo && state.value.ready)) return
        if (!allowed()) return state.update { Buds(Link.NoPermission) }
        if (adapter?.isEnabled != true) return state.update { Buds(Link.Off) }
        val device = pick() ?: return state.update { Buds(Link.NoDevice) }
        if (Prefs.address != device.address) Prefs.address = device.address
        job = scope.launch(Dispatchers.IO) {
            var left = tries
            while (isActive && left-- > 0) {
                state.value = Buds(Link.Connecting, device.name ?: "Redmi Buds 5")
                val worked = talk(device)
                if (!isActive) return@launch
                state.update { it.copy(link = Link.Away, finding = 0) }
                if (worked) left = tries.coerceAtMost(1)
                if (left > 0) delay(1500)
            }
        }
    }

    private suspend fun talk(device: BluetoothDevice): Boolean {
        val line = try {
            device.createRfcommSocketToServiceRecord(service).also { socket = it; it.connect() }
        } catch (e: IOException) {
            note("нет связи: ${e.message}")
            runCatching { socket?.close() }
            return false
        }
        note("связь открыта")
        out = Channel(Channel.UNLIMITED)
        waiting.clear()
        val mine = out
        val writer = scope.launch(Dispatchers.IO) {
            for (m in mine) {
                try { line.outputStream.write(m) } catch (_: IOException) { break }
                delay(25)
            }
        }
        // some firmware does not ask for a proof of its own: then the questions go out anyway
        val hurry = scope.launch { delay(4000); if (!state.value.ready) ask() }
        ask(Frame.CHALLENGE, bytes(1) + ByteArray(16).also { SecureRandom().nextBytes(it) })
        val cutter = Cutter()
        val buffer = ByteArray(2048)
        try {
            while (true) {
                val n = line.inputStream.read(buffer)
                if (n < 0) break
                cutter.feed(buffer.copyOf(n)).forEach(::hear)
            }
        } catch (e: IOException) {
            note("связь закрыта: ${e.message}")
        }
        hurry.cancel()
        writer.cancel()
        runCatching { line.close() }
        return state.value.ready
    }

    private fun ask(op: Int, body: ByteArray) {
        val n = number.getAndIncrement() and 0xFF
        waiting[n] = bytes(op) + body
        send(Frame(Frame.PHONE, op, n, body))
    }

    private fun send(f: Frame) {
        if (state.value.demo) return
        note("→ $f")
        out.trySend(f.encode())
    }

    private fun ask() {
        ask(Frame.INFO, bytes(0xFF, 0xFF, 0xFF, 0xFF))
        ask(Frame.RUN_INFO, bytes(0xFF, 0xFF, 0xFF, 0xFF))
        Proto.asked.forEach { ask(Frame.GET, bytes(0, it)) }
    }

    fun refresh() { if (state.value.ready && !state.value.demo) ask() else connect() }

    private fun hear(f: Frame) {
        note("← $f")
        if (f.isRequest) {
            when (f.op) {
                Frame.CHALLENGE -> if (f.body.size >= 17) send(Frame(Frame.REPLY, f.op, f.number, bytes(1) + Auth.answer(f.body.copyOfRange(1, 17))))
                Frame.CONFIRM -> { send(Frame(Frame.REPLY, f.op, f.number, bytes(1))); ask() }
                Frame.REPORT -> { state.update { Proto.report(it, f.body) }; send(Frame(Frame.REPLY, f.op, f.number, bytes())) }
                Frame.NOTIFY -> { state.update { Proto.config(it, f.body, true) }; send(Frame(Frame.REPLY, f.op, f.number, bytes())) }
            }
            return
        }
        val asked = waiting.remove(f.number)
        when (f.op) {
            Frame.CHALLENGE -> ask(Frame.CONFIRM, bytes(1, 0))
            Frame.INFO -> if (f.status == 0) state.update { Proto.info(it, f.body).copy(link = Link.Ready) }
            Frame.RUN_INFO -> state.update { Proto.run(it, f.body) }
            Frame.GET -> {
                val config = asked?.at(2)
                if (f.status != 0 || f.body.size < 4) {
                    if (config != null) state.update { it.copy(missing = it.missing + config) }
                } else {
                    state.update { Proto.config(it, f.body, false).let { s -> if (config == null) s else s.copy(missing = s.missing - config) } }
                }
            }
            Frame.SET, Frame.SET_MODE -> if (f.status != 0) { refused.update { it + 1 }; ask() } // show what is really set
        }
    }

    // What the screen shows changes at once; if the earbuds refuse, it is read back from them.

    private fun put(change: (Buds) -> Buds, vararg messages: Pair<Int, ByteArray>) {
        if (!state.value.ready) return
        state.update(change)
        messages.forEach { ask(it.first, it.second) }
    }

    private fun setting(change: (Buds) -> Buds, config: Int, vararg v: Int) = put(change, Frame.SET to Proto.set(config, *v))

    fun mode(m: Mode) = put({ it.copy(mode = m) }, Frame.SET_MODE to bytes(2, 4, m.code))
    fun depth(d: Depth) = setting({ it.copy(depth = d) }, Proto.STRENGTH, 1, d.code)
    fun air(a: Air) = setting({ it.copy(air = a) }, Proto.STRENGTH, 2, a.code)
    fun adaptive(on: Boolean) = setting({ it.copy(adaptive = on) }, Proto.ADAPTIVE, if (on) 1 else 0)
    fun sound(s: Sound) = setting({ it.copy(sound = s) }, Proto.PRESET, s.code)
    fun curve(levels: List<Int>) = put(
        { it.copy(curve = levels, sound = Sound.Own) },
        Frame.SET to Proto.set(Proto.PRESET, Sound.Own.code), Frame.SET to Proto.curve(levels),
    )
    fun wear(on: Boolean) = put({ it.copy(wear = on) }, Frame.SET_MODE to bytes(2, 6, if (on) 0 else 1))
    fun answer(on: Boolean) = setting({ it.copy(answer = on) }, Proto.ANSWER, if (on) 1 else 0)
    fun dual(on: Boolean) = setting({ it.copy(dual = on) }, Proto.DUAL, if (on) 1 else 0)
    fun spatial(on: Boolean) = setting({ it.copy(spatial = on) }, Proto.SPATIAL, if (on) 1 else 0)

    /** 0xFF leaves the other ear as it is. */
    fun tap(t: Touch, left: Boolean, code: Int) = setting(
        { s -> val old = s.taps[t] ?: (8 to 8); s.copy(taps = s.taps + (t to if (left) code to old.second else old.first to code)) },
        Proto.GESTURES, t.code, if (left) code else 0xFF, if (left) 0xFF else code,
    )
    fun cycle(left: Boolean, c: Cycle) = setting(
        { s -> val old = s.cycles ?: (7 to 7); s.copy(cycles = if (left) c.code to old.second else old.first to c.code) },
        Proto.CYCLE, if (left) c.code else 0xFF, if (left) 0xFF else c.code,
    )

    /** 1 left, 2 right, 3 both, 0 silence. */
    fun find(which: Int) {
        if (which == 0) setting({ it.copy(finding = 0) }, Proto.FIND, 0, 3)
        else put({ it.copy(finding = which) }, Frame.SET to Proto.set(Proto.FIND, 0, 3), Frame.SET to Proto.set(Proto.FIND, 1, which))
    }

    fun nextMode() = mode(when (state.value.mode) { Mode.Anc -> Mode.Clear; Mode.Clear -> Mode.Off; else -> Mode.Anc })
}
