package org.pyfold.yolobuds

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.pyfold.yolobuds.design.Form
import org.pyfold.yolobuds.design.Motion
import org.pyfold.yolobuds.design.YoloTheme
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.start(this)
        Ear.start(this)
        Note.channels(this)
        Engine.start(this)
        Ear.scope.launch {
            Ear.state.distinctUntilChangedBy { listOf(it.link, it.mode, it.left, it.right, it.case, it.name) }.collect { Widget.refresh(this@App, it) }
        }
    }
}

enum class Screen { Home, Sound, Touch, More, Smart, Find, Look, Listen, Device, Privacy, Log }

val tabs = listOf(Screen.Home, Screen.Sound, Screen.Touch, Screen.More)

object Nav {
    val stack = mutableStateListOf(Screen.Home)
    val top get() = stack.last()
    var deeper by mutableStateOf(true)
    fun go(s: Screen) { deeper = true; stack += s }
    fun back() { deeper = false; if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab(Screen.Home) }
    fun tab(s: Screen) {
        if (stack.size == 1 && top == s) return
        deeper = tabs.indexOf(s) > tabs.indexOf(stack.first())
        stack.clear()
        stack += s
    }
}

/** The person's own picture of the earbuds: made small and saved anew, so nothing about where it was taken stays. */
object Photo {
    var now by mutableStateOf<ImageBitmap?>(null)
    private fun file(c: Context) = File(c.filesDir, "photo.webp")
    fun load(c: Context) { now = BitmapFactory.decodeFile(file(c).path)?.asImageBitmap() }

    fun save(c: Context, from: Uri): Boolean = runCatching {
        val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, from)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = minOf(1f, 1600f / maxOf(info.size.width, info.size.height))
            d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
        file(c).outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }
        now = b.asImageBitmap()
    }.isSuccess

    fun drop(c: Context) { file(c).delete(); now = null }
}

/** The earbuds on their stage. Quiet is a solid halo behind them, openness is waves that go outwards. */
@Composable
fun BudsArt(modifier: Modifier, mode: Mode?, live: Boolean, accent: Color) {
    val own = Photo.now
    if (own != null) return Image(own, "Мои наушники", modifier, contentScale = ContentScale.Crop)
    val waves by animateFloatAsState(if (live && mode == Mode.Clear) 1f else 0f, Motion.move(), label = "waves")
    val shield by animateFloatAsState(if (live && mode == Mode.Anc) 1f else 0f, Motion.move(), label = "shield")
    val on by animateFloatAsState(if (live) 1f else 0.5f, Motion.fade(), label = "on")
    Box(
        modifier.drawBehind {
            val r = size.height / 2
            val w = waves.coerceAtLeast(0f)
            val s = shield.coerceAtLeast(0f)
            if (s > 0.01f) {
                drawCircle(accent.copy(alpha = 0.14f), r * (0.7f + 0.35f * s))
                drawCircle(accent.copy(alpha = 0.16f), r * (0.6f + 0.2f * s))
            }
            if (w > 0.01f) for (n in 0..3) drawCircle(accent.copy(alpha = (0.55f - 0.12f * n) * w.coerceAtMost(1f)), r * (0.75f + 0.24f * n * w), style = Stroke(3.dp.toPx()))
        },
    ) {
        Image(painterResource(R.drawable.buds), "Redmi Buds 5", Modifier.fillMaxSize().padding(14.dp).graphicsLayer { alpha = on; scaleX = 0.94f + 0.06f * on; scaleY = scaleX })
    }
}

class MainActivity : ComponentActivity() {
    var allowed by mutableStateOf(true)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = Ear.allowed()
        if (allowed) begin()
        else if (Build.VERSION.SDK_INT >= 31 && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) openSettings()
    }
    private val turnOn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { begin() }
    private val picture = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Photo.save(this@MainActivity, uri) }
            if (ok) Prefs.ownPhoto = true else Said.say("Это фото не открылось")
        }
    }

    fun askPermission() {
        val list = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (list.isEmpty()) begin() else ask.launch(list.toTypedArray())
    }

    fun askBluetooth() { runCatching { turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } }
    fun bluetoothSettings() { runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } }
    private fun openSettings() { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } }
    fun askPhoto() = picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    fun begin() {
        if (Ear.state.value.demo) return
        Ear.connect()
        Guard.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) { if (Prefs.ownPhoto) Photo.load(this@MainActivity) }
        setContent {
            val dark = when (Prefs.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
                window.isNavigationBarContrastEnforced = false
            }
            val seed = if (Prefs.system && Build.VERSION.SDK_INT >= 31) Color(getColor(android.R.color.system_accent1_500)) else Color(Prefs.seed)
            YoloTheme(seed, dark, Prefs.black, Form(Prefs.corners, Prefs.density)) { Root(this) }
        }
    }

    override fun onStart() {
        super.onStart()
        allowed = Ear.allowed()
        if (allowed) begin()
    }
}
