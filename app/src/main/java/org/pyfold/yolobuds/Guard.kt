package org.pyfold.yolobuds

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Buds.batteries() = listOfNotNull(
    left?.let { "Л ${it.level} %" }, right?.let { "П ${it.level} %" }, case?.let { "Кейс ${it.level} %" },
).joinToString("  ·  ")

object Note {
    private const val STATE = "state"
    private const val ALERT = "alert"

    fun channels(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(STATE, "Состояние наушников", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        m.createNotificationChannel(NotificationChannel(ALERT, "Заряд и потеря связи", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun open(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun state(c: Context, s: Buds): Notification {
        val b = Notification.Builder(c, STATE).setSmallIcon(R.drawable.ic_headphones).setContentIntent(open(c))
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(Prefs.seed)
            .setContentTitle(s.name)
            .setContentText(if (s.ready) s.batteries().ifEmpty { "На связи" } else "Ищу наушники")
        if (s.ready) {
            b.setSubText(s.mode?.title)
            Mode.entries.forEach { m ->
                b.addAction(Notification.Action.Builder(Icon.createWithResource(c, m.icon), m.title, Press.mode(c, m)).build())
            }
        }
        return b.build()
    }

    private fun alert(c: Context, id: Int, title: String, text: String) {
        val n = Notification.Builder(c, ALERT).setSmallIcon(R.drawable.ic_headphones).setContentIntent(open(c)).setAutoCancel(true)
            .setColor(Prefs.seed).setContentTitle(title).setContentText(text).build()
        runCatching { c.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    fun low(c: Context, level: Int) = alert(c, 2, "Наушники садятся", "Осталось $level %")
    fun lost(c: Context, s: Buds) = alert(c, 3, "Наушники отключились", s.batteries().ifEmpty { s.name })
}

/** Keeps the line open while the earbuds are near; leaves by itself when they go. */
class Guard : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var leaving: Job? = null
    private var had: Buds? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            ServiceCompat.startForeground(this, 1, Note.state(this, Ear.state.value), type)
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (had == null) {
            had = Buds()
            scope.launch {
                Ear.state.collect { s ->
                    getSystemService(NotificationManager::class.java).notify(1, Note.state(this@Guard, s))
                    if (s.ready) {
                        had = s
                        leaving?.cancel()
                        leaving = null
                    } else if (s.link == Link.NoPermission || s.link == Link.Off || s.link == Link.NoDevice) {
                        stopSelf()
                    } else if (leaving == null) {
                        leaving = launch {
                            delay(30_000)
                            if (Prefs.tellLost && had?.ready == true) Note.lost(this@Guard, had!!)
                            stopSelf()
                        }
                    }
                }
            }
        }
        Ear.connect(3)
        return START_NOT_STICKY
    }

    override fun onDestroy() = scope.cancel()

    companion object {
        fun start(c: Context) {
            if (!Prefs.background || !Ear.allowed()) return
            runCatching { c.startForegroundService(Intent(c, Guard::class.java)) }
        }
        fun stop(c: Context) { c.stopService(Intent(c, Guard::class.java)) }
    }
}

/** The system tells that something has connected or gone. */
class Arrival : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != BluetoothDevice.ACTION_ACL_CONNECTED || !Ear.allowed()) return
        @Suppress("DEPRECATION")
        val device = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        if (device.address != Ear.pick()?.address) return
        if (Prefs.background) Guard.start(c)
    }
}

/** Buttons of the notification and of the widget. */
class Press : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = coded<Mode>(i.getIntExtra("mode", -1)) ?: return
        if (Ear.state.value.ready) return Ear.mode(m)
        val wait = goAsync()
        Ear.scope.launch {
            Ear.connect()
            for (t in 0..15) { if (Ear.state.value.ready) break; delay(500) }
            Ear.mode(m)
            delay(300)
            wait.finish()
        }
    }

    companion object {
        fun mode(c: Context, m: Mode): PendingIntent =
            PendingIntent.getBroadcast(c, m.code, Intent(c, Press::class.java).putExtra("mode", m.code), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

class ModeTile : TileService() {
    private var job: Job? = null

    override fun onStartListening() {
        job = Ear.scope.launch(Dispatchers.Main) {
            Ear.state.collect { s ->
                val t = qsTile ?: return@collect
                t.label = "Наушники"
                t.state = if (!s.ready || s.mode == Mode.Off) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                t.subtitle = if (s.ready) s.mode?.title else "Подключить"
                t.icon = Icon.createWithResource(this@ModeTile, if (s.ready) s.mode?.icon ?: R.drawable.ic_headphones else R.drawable.ic_headphones)
                t.updateTile()
            }
        }
    }

    override fun onStopListening() { job?.cancel() }
    override fun onClick() { if (Ear.state.value.ready) Ear.nextMode() else Ear.connect() }
}

class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = ids.forEach { m.updateAppWidget(it, view(c, Ear.state.value)) }

    companion object {
        fun refresh(c: Context, s: Buds) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val ids = m.getAppWidgetIds(ComponentName(c, Widget::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, view(c, s))
        }

        private fun view(c: Context, s: Buds) = RemoteViews(c.packageName, R.layout.widget).apply {
            setTextViewText(R.id.title, s.name)
            setTextViewText(R.id.battery, if (s.ready) s.batteries().ifEmpty { "На связи" } else "Не подключены")
            setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            listOf(Mode.Anc to R.id.anc, Mode.Off to R.id.off, Mode.Clear to R.id.clear).forEach { (m, id) ->
                val on = s.ready && s.mode == m
                setInt(id, "setBackgroundResource", if (on) R.drawable.widget_on else R.drawable.widget_off)
                setInt(id, "setColorFilter", c.getColor(if (on) R.color.widget_on_ink else R.color.widget_ink))
                setOnClickPendingIntent(id, Press.mode(c, m))
            }
        }
    }
}
