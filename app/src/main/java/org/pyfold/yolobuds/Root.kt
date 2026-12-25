package org.pyfold.yolobuds

import org.pyfold.yolobuds.design.Wall
import org.pyfold.yolobuds.design.slab
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.pyfold.yolobuds.design.BigButton
import org.pyfold.yolobuds.design.Chip
import org.pyfold.yolobuds.design.Glyph
import org.pyfold.yolobuds.design.Group
import org.pyfold.yolobuds.design.Line
import org.pyfold.yolobuds.design.LocalForm
import org.pyfold.yolobuds.design.Motion
import org.pyfold.yolobuds.design.RoundButton
import org.pyfold.yolobuds.design.springy
import kotlin.math.roundToInt

val LocalHost = staticCompositionLocalOf<MainActivity> { error("no activity") }

/** One bottom sheet for the whole app. */
object Sheets {
    var now by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null)
        private set
    fun show(what: @Composable ColumnScope.() -> Unit) { now = what }
    fun hide() { now = null }
}

object Said {
    var text by mutableStateOf<String?>(null)
    fun say(what: String) { text = what }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(host: MainActivity) = Wall(Nav.top.toString().substringBefore('(').substringBefore('@').substringAfterLast('.')) { Rooms(host) }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Rooms(host: MainActivity) = CompositionLocalProvider(LocalHost provides host) {
    val c = MaterialTheme.colorScheme
    val s by Ear.state.collectAsStateWithLifecycle()
    val refused by Ear.refused.collectAsStateWithLifecycle()
    LaunchedEffect(refused) { if (refused > 0) Said.say("Наушники не приняли эту настройку") }
    Box(Modifier.fillMaxSize().background(c.background)) {
        if (!host.allowed && !s.demo) Welcome(host)
        else {
            Screens(s)
            Bottom(Modifier.align(Alignment.BottomCenter))
        }
        val sheet = Sheets.now
        if (sheet != null) {
            ModalBottomSheet(
                onDismissRequest = Sheets::hide,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                shape = LocalForm.current.shape(36).copy(bottomStart = CornerSize(0), bottomEnd = CornerSize(0)),
                containerColor = c.surfaceContainerLow,
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp).imePadding(), Arrangement.spacedBy(10.dp)) { sheet() }
            }
        }
    }
}

@Composable
private fun Screens(s: Buds) {
    BackHandler(Nav.stack.size > 1 || Nav.top != Screen.Home) { Nav.back() }
    val saved = rememberSaveableStateHolder()
    AnimatedContent(
        Nav.top,
        transitionSpec = {
            val way = if (Nav.deeper) 1 else -1
            (slideInHorizontally(Motion.move()) { way * it / 6 } + fadeIn(Motion.fade())) togetherWith
                (slideOutHorizontally(Motion.move()) { -way * it / 6 } + fadeOut(Motion.fade()))
        },
        label = "screen",
    ) { screen ->
        saved.SaveableStateProvider(screen.name) {
            when (screen) {
                Screen.Home -> HomeScreen(s)
                Screen.Sound -> SoundScreen(s)
                Screen.Touch -> TouchScreen(s)
                Screen.More -> MoreScreen(s)
                Screen.Smart -> SmartScreen()
                Screen.Find -> FindScreen(s)
                Screen.Look -> LookScreen()
                Screen.Listen -> ListenScreen(s)
                Screen.Device -> DeviceScreen(s)
                Screen.Privacy -> PrivacyScreen()
                Screen.Log -> LogScreen()
            }
        }
    }
}

/** Room for the system bars and for the bar that floats below. */
@Composable
fun room(top: Boolean = false): PaddingValues {
    val p = WindowInsets.safeDrawing.asPaddingValues()
    val side = 12.dp + p.calculateEndPadding(LayoutDirection.Ltr)
    return PaddingValues(side, if (top) p.calculateTopPadding() + 8.dp else 4.dp, side, p.calculateBottomPadding() + 112.dp)
}

@Composable
fun Tab(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room(true)), Arrangement.spacedBy(LocalForm.current.space(12))) {
        Text(title, Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        content()
    }
}

@Composable
fun Page(title: String, content: @Composable ColumnScope.() -> Unit) = Wall(title) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_arrow_back, "Назад", onClick = Nav::back)
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room()), Arrangement.spacedBy(LocalForm.current.space(12)), content = content)
    }
}

@Composable
fun SheetTitle(title: String, text: String? = null) {
    Column(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        if (text != null) Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun <T> Choice(title: String?, options: List<Pair<String, T>>, now: T, perRow: Int = 3, set: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
        if (title != null) Text(title, Modifier.padding(start = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.titleMedium)
        for (part in options.chunked(perRow)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            for ((name, v) in part) Chip(name, v == now, Modifier.weight(1f)) { set(v) }
            repeat(perRow - part.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A thick bar that is filled by the finger. */
@Composable
fun Fill(label: String, value: Int, @DrawableRes icon: Int, modifier: Modifier = Modifier, zero: String? = null, range: IntRange = 0..100, step: Int = 1, done: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    var held by remember { mutableStateOf<Int?>(null) }
    val set by rememberUpdatedState(done)
    val now = held ?: value
    fun at(x: Float, width: Int) = ((range.first + (x / width).coerceIn(0f, 1f) * (range.last - range.first)) / step).roundToInt() * step
    val corner = LocalForm.current.corner(22)
    Row(
        modifier.fillMaxWidth().height(60.dp).slab(LocalForm.current.shape(22), c.surfaceContainerHighest)
            .drawBehind {
                val part = (now - range.first).toFloat() / (range.last - range.first)
                if (part > 0f) drawRoundRect(c.primaryContainer, size = Size((size.width * part).coerceAtLeast(corner.toPx() * 2), size.height), cornerRadius = CornerRadius(corner.toPx()))
            }
            .pointerInput(range, step) { detectTapGestures { set(at(it.x, size.width)) } }
            .pointerInput(range, step) {
                detectHorizontalDragGestures(onDragEnd = { held?.let(set); held = null }, onDragCancel = { held = null }) { change, _ ->
                    change.consume()
                    held = at(change.position.x, size.width)
                }
            }
            .semantics(true) {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(now.toFloat(), range.first.toFloat()..range.last.toFloat())
                setProgress { set((it / step).roundToInt() * step); true }
            }
            .padding(horizontal = 18.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Glyph(icon)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (now == 0 && zero != null) zero else "$now %", style = MaterialTheme.typography.labelLarge)
    }
}

/** Ten bars drawn with one sweep of the finger. */
@Composable
fun CurveEditor(levels: List<Int>, enabled: Boolean, done: (List<Int>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    var held by remember { mutableStateOf<List<Int>?>(null) }
    val current by rememberUpdatedState(levels)
    val set by rememberUpdatedState(done)
    val now = held ?: levels
    val round = LocalForm.current.corner(12)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).height(230.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var list = current
                    fun draw(x: Float, y: Float) {
                        val band = (x / size.width * 10).toInt().coerceIn(0, 9)
                        val level = (6 - y / size.height * 12).roundToInt().coerceIn(-6, 6)
                        if (list[band] != level) {
                            list = list.toMutableList().also { it[band] = level }
                            held = list
                            if (Prefs.buzz) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                    down.consume()
                    draw(down.position.x, down.position.y)
                    while (true) {
                        val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        e.consume()
                        if (!e.pressed) break
                        draw(e.position.x, e.position.y)
                    }
                    if (list != current) set(list)
                    held = null
                }
            },
        Arrangement.spacedBy(5.dp),
    ) {
        now.forEachIndexed { i, l ->
            val hz = Proto.bands[i]
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Text(if (l > 0) "+$l" else "$l", color = if (l == 0) c.onSurfaceVariant else c.primary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Box(
                    Modifier.weight(1f).fillMaxWidth().slab(LocalForm.current.shape(12), c.surfaceContainerHighest)
                        .drawBehind {
                            val h = size.height * ((l + 6) / 12f).coerceAtLeast(0.09f)
                            drawRoundRect(if (enabled) c.primary else c.outline, Offset(0f, size.height - h), Size(size.width, h), CornerRadius(round.toPx()))
                        }
                        .semantics {
                            contentDescription = "$hz герц"
                            progressBarRangeInfo = ProgressBarRangeInfo(l.toFloat(), -6f..6f, 11)
                            if (enabled) setProgress { v -> set(current.toMutableList().also { it[i] = v.roundToInt().coerceIn(-6, 6) }); true }
                        },
                )
                Text(if (hz >= 1000) "${hz / 1000}к" else "$hz", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Bottom(modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to c.background.copy(alpha = 0.9f), 0.8f to c.background))
            .navigationBarsPadding().padding(horizontal = 12.dp).padding(top = 20.dp, bottom = 8.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        Saying()
        AnimatedContent(
            Nav.top in tabs,
            transitionSpec = { (slideInVertically(Motion.move()) { it } + fadeIn()) togetherWith (slideOutVertically(Motion.move()) { it } + fadeOut()) },
            label = "bar",
        ) {
            if (it) {
                val shape = LocalForm.current.shape(36)
                Row(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().slab(shape, c.surfaceContainerHigh).padding(6.dp),
                    Arrangement.SpaceBetween, Alignment.CenterVertically,
                ) {
                    TabButton(R.drawable.ic_headphones, "Наушники", Screen.Home)
                    TabButton(R.drawable.ic_graphic_eq, "Звук", Screen.Sound)
                    TabButton(R.drawable.ic_touch_app, "Жесты", Screen.Touch)
                    TabButton(R.drawable.ic_settings, "Ещё", Screen.More)
                }
            } else Spacer(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RowScope.TabButton(@DrawableRes icon: Int, text: String, to: Screen) {
    val on = Nav.top == to
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val back by animateColorAsState(if (on) c.primaryContainer else c.primaryContainer.copy(alpha = 0f), Motion.fade(), label = "back")
    val ink = if (on) c.onPrimaryContainer else c.onSurfaceVariant
    Column(
        Modifier.weight(1f).springy(source, 0.92f).slab(LocalForm.current.shape(30), back)
            .clickable(source, null, role = Role.Tab) { Nav.tab(to) }.semantics { selected = on }.padding(vertical = 9.dp),
        Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
    ) {
        Glyph(icon, tint = ink, size = 26.dp)
        Text(text, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun Saying() {
    val c = MaterialTheme.colorScheme
    var last by remember { mutableStateOf("") }
    val text = Said.text
    LaunchedEffect(text) {
        if (text != null) {
            last = text
            delay(3500)
            Said.text = null
        }
    }
    AnimatedVisibility(text != null, enter = fadeIn() + scaleIn(Motion.move(), 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
        Text(
            text ?: last,
            Modifier.slab(CircleShape, c.inverseSurface).padding(horizontal = 22.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = c.inverseOnSurface, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Welcome(host: MainActivity) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        BudsArt(Modifier.fillMaxWidth().height(260.dp).slab(LocalForm.current.shape(36), c.primaryContainer), Mode.Anc, true, c.primary)
        Text("YoloBuds", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.displaySmall)
        Text("Redmi Buds 5 без аккаунта и интернета", Modifier.padding(start = 8.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
        Group {
            Line("Нет выхода в сеть", text = "У приложения нет права на интернет", icon = R.drawable.ic_shield)
            Line("Место не нужно", text = "Видны только сопряжённые устройства", icon = R.drawable.ic_block)
            Line("Всё под рукой", text = "Плитка, виджет и кнопки в уведомлении", icon = R.drawable.ic_bolt)
        }
        BigButton("Разрешить Bluetooth", Modifier.fillMaxWidth(), R.drawable.ic_headphones, onClick = host::askPermission)
        BigButton("Посмотреть без наушников", Modifier.fillMaxWidth(), quiet = true, onClick = Ear::demo)
    }
}
