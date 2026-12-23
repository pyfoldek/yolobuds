package org.pyfold.yolobuds

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.pyfold.yolobuds.design.BigButton
import org.pyfold.yolobuds.design.Chip
import org.pyfold.yolobuds.design.Field
import org.pyfold.yolobuds.design.Glyph
import org.pyfold.yolobuds.design.Group
import org.pyfold.yolobuds.design.Line
import org.pyfold.yolobuds.design.LocalForm
import org.pyfold.yolobuds.design.Motion
import org.pyfold.yolobuds.design.RoundButton
import org.pyfold.yolobuds.design.Tile
import org.pyfold.yolobuds.design.Toggle
import org.pyfold.yolobuds.design.springy
import java.time.format.TextStyle
import java.util.Locale

private fun span(minutes: Int) = if (minutes < 60) "$minutes мин" else "${minutes / 60} ч" + if (minutes % 60 > 0) " ${minutes % 60} мин" else ""

// ---- the first tab ----

@Composable
fun HomeScreen(s: Buds) = Tab(s.name) {
    val c = MaterialTheme.colorScheme
    val form = LocalForm.current
    Column(Modifier.fillMaxWidth().clip(form.shape(36)).background(c.primaryContainer)) {
        BudsArt(Modifier.fillMaxWidth().height(250.dp), s.mode, s.ready, c.primary)
        if (s.ready) Row(Modifier.fillMaxWidth().padding(10.dp), Arrangement.spacedBy(8.dp)) {
            Charge("Левый", s.left)
            Charge("Кейс", s.case)
            Charge("Правый", s.right)
        } else Text(
            when (s.link) {
                Link.Connecting -> "Подключаюсь"
                Link.Off -> "Bluetooth выключен"
                Link.NoDevice -> "Наушники не сопряжены с телефоном"
                else -> "Нет связи. Открой кейс или надень наушники"
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            color = c.onPrimaryContainer, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
        )
    }
    if (!s.ready) Offline(s) else {
        Engine.forecast(s.lowest.takeIf { !s.demo })?.let { Text("Хватит примерно на ${span(it)}", Modifier.fillMaxWidth(), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
        Modes(s)
        Scenes()
        Music(s)
    }
    if (s.demo) BigButton("Выйти из просмотра", Modifier.fillMaxWidth(), R.drawable.ic_close, quiet = true) { Ear.close(); if (Ear.allowed()) Ear.connect() }
}

@Composable
private fun Offline(s: Buds) {
    val host = LocalHost.current
    when (s.link) {
        Link.Connecting -> {}
        Link.Off -> BigButton("Включить Bluetooth", Modifier.fillMaxWidth(), R.drawable.ic_bolt, onClick = host::askBluetooth)
        Link.NoDevice -> BigButton("Сопряжение", Modifier.fillMaxWidth(), R.drawable.ic_add, onClick = host::bluetoothSettings)
        else -> BigButton("Подключить", Modifier.fillMaxWidth(), R.drawable.ic_headphones, onClick = host::begin)
    }
    if (s.link != Link.Connecting) {
        BigButton("Выбрать другие наушники", Modifier.fillMaxWidth(), R.drawable.ic_devices, quiet = true) { Sheets.show { PickSheet() } }
        BigButton("Посмотреть без наушников", Modifier.fillMaxWidth(), quiet = true, onClick = Ear::demo)
    }
}

@SuppressLint("MissingPermission")
@Composable
fun PickSheet() {
    val list = remember { Ear.paired() }
    SheetTitle("Какие наушники?", "Здесь всё, что сопряжено с телефоном. Полностью поддержаны Redmi Buds 5, похожие модели Redmi могут работать частично.")
    Group {
        if (list.isEmpty()) Line("Пока ничего", text = "Сначала сопряги наушники в настройках Bluetooth")
        for (d in list) Line(d.name ?: "Без имени", icon = R.drawable.ic_headphones, onClick = {
            Sheets.hide()
            Prefs.address = d.address
            Ear.close()
            Ear.connect()
        }) { if (d.address == Prefs.address) Glyph(R.drawable.ic_check, tint = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun RowScope.Charge(name: String, cell: Cell?) {
    val c = MaterialTheme.colorScheme
    val low = cell != null && !cell.charging && cell.level <= 20
    Column(
        Modifier.weight(1f).clip(LocalForm.current.shape(26)).background(if (low) c.errorContainer else c.surface).padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        val ink = if (low) c.onErrorContainer else c.onSurface
        Text(name, color = if (low) ink else c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (cell == null) "нет" else "${cell.level} %", color = ink, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            if (cell?.charging == true) Glyph(R.drawable.ic_bolt, tint = c.primary, size = 20.dp)
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f))) {
            Box(Modifier.fillMaxWidth((cell?.level ?: 0) / 100f).fillMaxHeight().clip(CircleShape).background(if (low) c.error else c.primary))
        }
    }
}

@Composable
private fun Modes(s: Buds) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    Column(Modifier.fillMaxWidth().clip(LocalForm.current.shape(36)).background(c.surfaceContainer).padding(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in Mode.entries) {
                val on = s.mode == m
                val source = remember { MutableInteractionSource() }
                val back by animateColorAsState(if (on) c.primary else c.surfaceContainerHighest, Motion.fade(), label = "back")
                val ink by animateColorAsState(if (on) c.onPrimary else c.onSurface, Motion.fade(), label = "ink")
                val corner by animateDpAsState(LocalForm.current.corner(if (on) 44 else 28), Motion.move(), label = "corner")
                Column(
                    Modifier.weight(1f).springy(source, 0.93f).height(112.dp).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(back)
                        .clickable(source, null, role = Role.RadioButton) {
                            if (Prefs.buzz) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            Ear.mode(m)
                        }
                        .semantics { selected = on },
                    Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Glyph(m.icon, tint = ink, size = 36.dp)
                    Text(m.title, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        if (s.has(Proto.STRENGTH)) {
            if (s.mode == Mode.Anc && s.adaptive != true) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
                for (d in Depth.entries) Chip(d.title, s.depth == d, Modifier.weight(1f)) { Ear.depth(d) }
            }
            if (s.mode == Mode.Clear) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
                for (a in Air.entries) Chip(a.title, s.air == a, Modifier.weight(1f)) { Ear.air(a) }
            }
        }
        if (s.mode == Mode.Anc && s.adaptive != null && s.has(Proto.ADAPTIVE)) Toggle("Подстраивать самому", s.adaptive, "Глубина по шуму вокруг", onChange = Ear::adaptive)
    }
}

@Composable
private fun Scenes() {
    val c = MaterialTheme.colorScheme
    val scenes = Prefs.scenes
    Text("Сцены", Modifier.padding(start = 20.dp), color = c.primary, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        scenes.forEachIndexed { i, scene ->
            val source = remember { MutableInteractionSource() }
            Column(
                Modifier.springy(source).width(124.dp).clip(LocalForm.current.shape(28)).background(c.secondaryContainer)
                    .combinedClickable(source, null, onLongClickLabel = "Изменить", onLongClick = { Sheets.show { SceneSheet(i) } }) { scene.apply(); Said.say(scene.name) }
                    .padding(16.dp),
                Arrangement.spacedBy(14.dp),
            ) {
                Glyph(Scene.icons[scene.icon.coerceIn(Scene.icons.indices)], tint = c.onSecondaryContainer, size = 32.dp)
                Text(scene.name, color = c.onSecondaryContainer, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Tile(Modifier.width(124.dp), c.surfaceContainer, padding = androidx.compose.foundation.layout.PaddingValues(16.dp), onClick = { Sheets.show { SceneSheet(-1) } }) {
            Glyph(R.drawable.ic_add, tint = c.primary, size = 32.dp)
            Text("Своя", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
    Text("Нажатие включает сцену, долгое нажатие открывает её настройку", Modifier.padding(horizontal = 20.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SceneSheet(at: Int) {
    val old = Prefs.scenes.getOrNull(at)
    var name by remember { mutableStateOf(old?.name ?: "") }
    var icon by remember { mutableIntStateOf(old?.icon ?: 4) }
    var volume by remember { mutableIntStateOf(old?.volume ?: 0) }
    fun save(s: Scene) {
        Prefs.scenes = Prefs.scenes.toMutableList().also { if (at < 0) it += s else it[at] = s }
        Sheets.hide()
    }
    SheetTitle(old?.name ?: "Новая сцена", "Сцена запоминает режим, его глубину и звук наушников.")
    Field(name, "Название", icon = R.drawable.ic_edit) { name = it.take(20) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Scene.icons.forEachIndexed { i, id ->
            val on = icon == i
            Box(
                Modifier.weight(1f).height(56.dp).clip(LocalForm.current.shape(if (on) 26 else 18)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(role = Role.RadioButton) { icon = i }.semantics { contentDescription = "Значок ${i + 1}"; selected = on },
                Alignment.Center,
            ) { Glyph(id, tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) }
        }
    }
    Fill("Громкость", volume, R.drawable.ic_volume_up, zero = "не менять", step = 5) { volume = it }
    val good = name.isNotBlank()
    if (old != null) BigButton("Сохранить", Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = good) { save(old.copy(name = name.trim(), icon = icon, volume = volume)) }
    BigButton("Взять то, что включено сейчас", Modifier.fillMaxWidth(), R.drawable.ic_headphones, quiet = old != null, enabled = good && Ear.state.value.ready) {
        save(Scene.from(name.trim(), icon, Ear.state.value, volume))
    }
    if (old != null) BigButton("Удалить", Modifier.fillMaxWidth(), R.drawable.ic_delete, quiet = true) {
        Prefs.scenes = Prefs.scenes.filterIndexed { i, _ -> i != at }
        Sheets.hide()
    }
}

@Composable
private fun Music(s: Buds) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    var volume by remember { mutableIntStateOf(Engine.volume()) }
    DisposableEffect(Unit) {
        val r = object : android.content.BroadcastReceiver() { override fun onReceive(x: android.content.Context, i: android.content.Intent) { volume = Engine.volume() } }
        androidx.core.content.ContextCompat.registerReceiver(context, r, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(r) }
    }
    val playing by Engine.playing.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().clip(LocalForm.current.shape(36)).background(c.surfaceContainer).padding(10.dp), Arrangement.spacedBy(8.dp)) {
        Fill("Громкость", volume, R.drawable.ic_volume_up) { Engine.volume(it); volume = Engine.volume() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Назад", Modifier.weight(1f), quiet = true) { Engine.press(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
            BigButton(if (playing) "Пауза" else "Пуск", Modifier.weight(1f)) { Engine.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
            BigButton("Дальше", Modifier.weight(1f), quiet = true) { Engine.press(KeyEvent.KEYCODE_MEDIA_NEXT) }
        }
        if (s.has(Proto.FIND)) BigButton("Найти наушники", Modifier.fillMaxWidth(), R.drawable.ic_search, quiet = true) { Nav.go(Screen.Find) }
    }
}

@Composable
private fun NeedBuds(s: Buds) {
    if (!s.ready) Group { Line("Наушники не подключены", text = "Настройки появятся, когда они выйдут на связь", icon = R.drawable.ic_link_off, onClick = { Nav.tab(Screen.Home) }) }
}

// ---- sound ----

@Composable
fun SoundScreen(s: Buds) = Tab("Звук") {
    NeedBuds(s)
    if (!s.ready) return@Tab
    val editable = s.has(Proto.CURVE) && s.curve != null
    if (s.has(Proto.PRESET)) Group(title = "Готовый звук") {
        Choice(null, Sound.entries.filter { it != Sound.Own || editable }.map { it.title to it }, s.sound) { v -> v?.let(Ear::sound) }
    }
    if (editable) {
        Group(title = "Эквалайзер") {
            CurveEditor(s.curve!!, true, Ear::curve)
            Text("Проведи пальцем по всем полосам сразу", Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Group(title = "Кривые") {
            val all = Curve.builtIn + Prefs.curves
            Choice(null, all.map { it.name to it.levels }, if (s.sound == Sound.Own) s.curve else null) { Ear.curve(it!!) }
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                BigButton("Сохранить свою", Modifier.weight(1f), R.drawable.ic_add) { Sheets.show { CurveSheet() } }
                if (Prefs.curves.isNotEmpty()) RoundButton(R.drawable.ic_delete, "Удалить свои кривые", Modifier.align(Alignment.CenterVertically)) { Sheets.show { CurvesSheet() } }
            }
        }
    } else Group { Line("Своей кривой нет", text = "Наушники не сообщили о ручном эквалайзере, доступны только готовые варианты", icon = R.drawable.ic_graphic_eq) }
    if (s.spatial != null && s.has(Proto.SPATIAL)) Group { Toggle("Адаптивный звук", s.spatial, "Подстройка под форму уха", R.drawable.ic_auto_awesome, Ear::spatial) }
}

@Composable
private fun CurveSheet() {
    var name by remember { mutableStateOf("") }
    SheetTitle("Сохранить кривую")
    Field(name, "Название", icon = R.drawable.ic_edit) { name = it.take(16) }
    BigButton("Сохранить", Modifier.fillMaxWidth(), R.drawable.ic_check, enabled = name.isNotBlank()) {
        Ear.state.value.curve?.let { Prefs.curves = Prefs.curves + Curve(name.trim(), it) }
        Sheets.hide()
    }
}

@Composable
private fun CurvesSheet() {
    SheetTitle("Удалить кривую")
    Group { for (v in Prefs.curves) Line(v.name, icon = R.drawable.ic_graphic_eq, onClick = { Prefs.curves = Prefs.curves - v; if (Prefs.curves.isEmpty()) Sheets.hide() }) { Glyph(R.drawable.ic_delete, tint = MaterialTheme.colorScheme.error) } }
}

// ---- touches ----

@Composable
fun TouchScreen(s: Buds) = Tab("Жесты") {
    NeedBuds(s)
    if (!s.ready) return@Tab
    var left by rememberSaveable { mutableStateOf(true) }
    if (!s.has(Proto.GESTURES)) {
        Group { Line("Жесты не меняются", text = "Наушники не дали доступ к этой настройке", icon = R.drawable.ic_block) }
        return@Tab
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (side in listOf(true, false)) Chip(if (side) "Левый" else "Правый", left == side, Modifier.weight(1f)) { left = side }
    }
    Group {
        for (t in Touch.entries) {
            val pair = s.taps[t]
            // what the earbuds did not mention, they may not have
            if (pair == null && t == Touch.Single) continue
            val code = pair?.let { if (left) it.first else it.second }
            val options: List<Coded> = if (t == Touch.Hold) HoldAct.entries else Act.entries
            Line(t.title, text = options.firstOrNull { it.code == code }?.title ?: "Не задано", icon = R.drawable.ic_touch_app, onClick = {
                val side = left
                Sheets.show {
                    SheetTitle(t.title, if (side) "Левый наушник" else "Правый наушник")
                    Group { for (o in options) Line(o.title, onClick = { Ear.tap(t, side, o.code); Sheets.hide() }) { if (o.code == code) Glyph(R.drawable.ic_check, tint = MaterialTheme.colorScheme.primary) } }
                    BigButton("На оба наушника", Modifier.fillMaxWidth(), quiet = true, enabled = code != null) { Ear.tap(t, !side, code!!); Sheets.hide() }
                }
            }) { Glyph(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    val hold = s.taps[Touch.Hold]?.let { if (left) it.first else it.second }
    if (hold == HoldAct.Noise.code && s.cycles != null && s.has(Proto.CYCLE)) Group(title = "Удержание переключает") {
        Choice(null, Cycle.entries.map { it.title to it.code }, if (left) s.cycles.first else s.cycles.second, 1) { v -> coded<Cycle>(v)?.let { Ear.cycle(left, it) } }
    }
}

// ---- the rest ----

@Composable
fun MoreScreen(s: Buds) = Tab("Ещё") {
    @Composable
    fun Go(title: String, text: String, icon: Int, to: Screen) = Line(title, text = text, icon = icon, onClick = { Nav.go(to) }) { Glyph(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    Group {
        Go("Умный режим", "Музыка, пауза, звонок, громкость", R.drawable.ic_auto_awesome, Screen.Smart)
        Go("Наушники", "Датчик, два устройства, звонки", R.drawable.ic_headphones, Screen.Device)
        if (s.has(Proto.FIND)) Go("Найти", "Громкий сигнал в наушнике", R.drawable.ic_search, Screen.Find)
        Go("Прослушивание", "Сколько часов за неделю", R.drawable.ic_schedule, Screen.Listen)
    }
    Group {
        Go("Оформление", "Цвет, форма, своё фото", R.drawable.ic_palette, Screen.Look)
        Go("Приватность", "Что приложение знает и хранит", R.drawable.ic_shield, Screen.Privacy)
        Go("Диагностика", "Разговор с наушниками", R.drawable.ic_bug_report, Screen.Log)
    }
    Text("YoloBuds ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth().padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
}

@Composable
fun SmartScreen() = Page("Умный режим") {
    val modes = listOf("Не менять" to -1) + Mode.entries.map { it.title to it.code }
    Group {
        Toggle("Менять режим самому", Prefs.smart, "Музыка играет: тишина. Пауза: слышно, что вокруг", R.drawable.ic_auto_awesome) { Prefs.smart = it; Engine.react() }
        if (Prefs.smart) {
            Choice("Когда играет музыка", modes, Prefs.onPlay, 2) { Prefs.onPlay = it; Engine.react() }
            Choice("На паузе", modes, Prefs.onPause, 2) { Prefs.onPause = it; Engine.react() }
            Choice("Во время звонка", modes, Prefs.onCall, 2) { Prefs.onCall = it; Engine.react() }
        }
    }
    Group(title = "Громкость") {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            Fill("Потолок", Prefs.limit, R.drawable.ic_hearing, zero = "нет", step = 5) { Prefs.limit = it }
            Fill("При подключении", Prefs.startVolume, R.drawable.ic_volume_up, zero = "не менять", step = 5) { Prefs.startVolume = it }
        }
    }
    Group(title = "Напоминания") {
        Choice("Предупредить о заряде", listOf("Нет" to 0, "10 %" to 10, "20 %" to 20, "30 %" to 30), Prefs.lowAt, 4) { Prefs.lowAt = it }
        Toggle("Потеря связи", Prefs.tellLost, "Уведомить, если наушники пропали", R.drawable.ic_notifications_active) { Prefs.tellLost = it }
    }
    val context = LocalContext.current
    Group {
        Toggle("Работать в фоне", Prefs.background, "Нужно для умного режима, плитки и уведомления с кнопками", R.drawable.ic_bolt) { Prefs.background = it; if (it) Guard.start(context) else Guard.stop(context) }
    }
}

@Composable
fun DeviceScreen(s: Buds) = Page("Наушники") {
    NeedBuds(s)
    if (s.ready) Group {
        if (s.wear != null) Toggle("Датчик ношения", s.wear, "Пауза, когда наушник вынут", R.drawable.ic_hearing, Ear::wear)
        if (s.dual != null && s.has(Proto.DUAL)) Toggle("Два устройства сразу", s.dual, "Например, телефон и ноутбук", R.drawable.ic_devices, Ear::dual)
        if (s.answer != null && s.has(Proto.ANSWER)) Toggle("Отвечать самому", s.answer, "Поднять трубку, если наушники надеты", R.drawable.ic_call, Ear::answer)
        if (s.firmware != null) Line("Прошивка", text = s.firmware, icon = R.drawable.ic_settings)
        if (s.chip != null) Line("Код модели", text = s.chip, icon = R.drawable.ic_tune)
    }
    BigButton("Выбрать другие наушники", Modifier.fillMaxWidth(), R.drawable.ic_devices, quiet = true) { Sheets.show { PickSheet() } }
}

@Composable
fun FindScreen(s: Buds) = Page("Найти") {
    val c = MaterialTheme.colorScheme
    NeedBuds(s)
    if (!s.ready) return@Page
    DisposableEffect(Unit) { onDispose { if (Ear.state.value.finding != 0) Ear.find(0) } }
    Column(Modifier.fillMaxWidth().clip(LocalForm.current.shape(28)).background(c.errorContainer).padding(20.dp)) {
        Text("Сними наушники", color = c.onErrorContainer, style = MaterialTheme.typography.titleLarge)
        Text("Сигнал громкий и может повредить слух", color = c.onErrorContainer, style = MaterialTheme.typography.bodyLarge)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((which, name) in listOf(1 to "Левый", 2 to "Правый")) {
            val on = s.finding and which != 0
            Tile(Modifier.weight(1f).height(170.dp), if (on) c.primary else c.surfaceContainer, LocalForm.current.shape(36), onClick = { Ear.find(s.finding xor which) }) {
                Glyph(if (on) R.drawable.ic_notifications_active else R.drawable.ic_headphones, tint = if (on) c.onPrimary else c.primary, size = 48.dp)
                Spacer(Modifier.weight(1f))
                Text(name, color = if (on) c.onPrimary else c.onSurface, style = MaterialTheme.typography.titleLarge)
                Text(if (on) "Звучит" else "Позвать", color = if (on) c.onPrimary else c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    BigButton(if (s.finding == 0) "Позвать оба" else "Остановить", Modifier.fillMaxWidth(), R.drawable.ic_notifications_active) { Ear.find(if (s.finding == 0) 3 else 0) }
}

@Composable
fun ListenScreen(s: Buds) = Page("Прослушивание") {
    val c = MaterialTheme.colorScheme
    val week = remember(Prefs.listened) { Engine.week() }
    val most = week.maxOf { it.second }.coerceAtLeast(60)
    Column(Modifier.fillMaxWidth().clip(LocalForm.current.shape(36)).background(c.surfaceContainer).padding(20.dp), Arrangement.spacedBy(4.dp)) {
        Text(span(week.last().second), style = MaterialTheme.typography.displaySmall)
        Text("сегодня, за неделю ${span(week.sumOf { it.second })}", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp).height(190.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            week.forEachIndexed { i, (day, min) ->
                Column(Modifier.weight(1f).fillMaxHeight().semantics(true) { contentDescription = "${day.dayOfMonth}: ${span(min)}" }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight((min.toFloat() / most).coerceAtLeast(0.05f)).clip(LocalForm.current.shape(14)).background(if (i == 6) c.primary else c.primaryContainer))
                    }
                    Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("ru")), color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    val left = Engine.forecast(s.lowest.takeIf { s.ready && !s.demo })
    Group {
        Line("Заряда хватит", text = if (left != null) "Примерно на ${span(left)}" else "Оценка появится, когда наушники сядут на 5 %", icon = R.drawable.ic_battery_full)
        Line("Стереть историю", text = "Время прослушивания и замеры заряда", icon = R.drawable.ic_delete, onClick = { Prefs.listened = "{}"; Prefs.samples = "[]"; Said.say("Стёрто") })
    }
}

private val palette = listOf(0xFF6750A4, 0xFF3F5BD9, 0xFF0277BD, 0xFF00796B, 0xFF2E7D32, 0xFF827717, 0xFFE65100, 0xFFC62828, 0xFFAD1457, 0xFF5D4037, 0xFF616161).map { it.toInt() }

@Composable
fun LookScreen() = Page("Оформление") {
    val host = LocalHost.current
    val c = MaterialTheme.colorScheme
    BudsArt(Modifier.fillMaxWidth().height(200.dp).clip(LocalForm.current.shape(36)).background(c.primaryContainer), Mode.Anc, true, c.primary)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton("Своё фото", Modifier.weight(1f), R.drawable.ic_photo_camera, onClick = host::askPhoto)
        if (Photo.now != null) BigButton("Вернуть", Modifier.weight(1f), R.drawable.ic_restart_alt, quiet = true) { Photo.drop(host); Prefs.ownPhoto = false }
    }
    Group(title = "Цвет") {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            palette.forEachIndexed { i, v ->
                val on = !Prefs.system && Prefs.seed == v
                Box(
                    Modifier.size(56.dp).clip(LocalForm.current.shape(if (on) 28 else 18)).background(Color(v))
                        .clickable(role = Role.RadioButton) { Prefs.system = false; Prefs.seed = v }.semantics { contentDescription = "Цвет ${i + 1}"; selected = on },
                    Alignment.Center,
                ) { if (on) Glyph(R.drawable.ic_check, tint = Color.White, size = 30.dp) }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) Toggle("Цвет обоев", Prefs.system, icon = R.drawable.ic_palette) { Prefs.system = it }
        Choice("Тема", listOf("Система" to 0, "Светлая" to 1, "Тёмная" to 2), Prefs.theme) { Prefs.theme = it }
        Toggle("Чёрный фон", Prefs.black, "В тёмной теме, для AMOLED") { Prefs.black = it }
    }
    Group(title = "Форма") {
        Choice("Скругление", listOf("Мало" to 0.5f, "Средне" to 0.8f, "Много" to 1f, "Очень" to 1.3f), Prefs.corners, 4) { Prefs.corners = it }
        Choice("Плотность", listOf("Плотно" to 0.8f, "Обычно" to 1f, "Свободно" to 1.2f), Prefs.density) { Prefs.density = it }
        Toggle("Вибрация", Prefs.buzz, "При выборе режима и в эквалайзере") { Prefs.buzz = it }
    }
}

@Composable
fun PrivacyScreen() = Page("Приватность") {
    Group {
        Line("Интернет", text = "Права нет. Отправить что-либо приложение не может", icon = R.drawable.ic_shield)
        Line("Место и поиск устройств", text = "Не запрашиваются. Видны только сопряжённые устройства", icon = R.drawable.ic_block)
        Line("Музыка", text = "Видно только, играет ли что-то. Названия песен недоступны", icon = R.drawable.ic_volume_up)
        Line("Что хранится", text = "Настройки, адрес наушников, минуты прослушивания за 30 дней и замеры заряда. В резервную копию не попадает", icon = R.drawable.ic_schedule)
    }
}

@Composable
fun LogScreen() = Page("Диагностика") {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val log by Ear.log.collectAsStateWithLifecycle()
    Text("Если какая-то настройка не работает, скопируй этот журнал: по нему видно, что ответили наушники. Он живёт только в памяти.", Modifier.padding(horizontal = 12.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton("Скопировать", Modifier.weight(1f), R.drawable.ic_content_copy, enabled = log.isNotEmpty()) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("YoloBuds", log.joinToString("\n")))
            Said.say("Скопировано")
        }
        BigButton("Спросить", Modifier.weight(1f), R.drawable.ic_restart_alt, quiet = true, onClick = Ear::refresh)
    }
    Column(Modifier.fillMaxWidth().clip(LocalForm.current.shape(28)).background(c.surfaceContainer).padding(16.dp), Arrangement.spacedBy(4.dp)) {
        if (log.isEmpty()) Text("Пока пусто", style = MaterialTheme.typography.bodyLarge)
        for (l in log.takeLast(120)) Text(l, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}
