package me.kavishdevar.librepods.bluetooth

import android.app.*
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.services.ConnectionTrace

internal object HyperBle {
    data class Reading(val value: Int, val at: Long)
    data class Row(val id: Int, val model: String, val rssi: Int, val time: Long,
        val left: Reading?, val right: Reading?, val case: Reading?,
        val lid: String, val ears: String, val count: Int)
    private class Track(val id: Int) {
        val signal = ArrayDeque<Int>()
        var row: Row? = null
        var candidate: Int? = null
        var streak = 0
        var last = -1L
    }
    val rows = MutableStateFlow<List<Row>>(emptyList())
    val selected = MutableStateFlow(0)
    val auto = MutableStateFlow(false)
    val notify = MutableStateFlow(false)
    val recording = MutableStateFlow(false)
    private val tracks = linkedMapOf<String, Track>()
    private val log = ArrayDeque<String>()
    private var sequence = 0
    private var start = 0L
    private var route: String? = null
    private var armedRoute: String? = null
    private var lastNotice = ""
    private var noticeAt = 0L
    private var paused = 0L
    private var stable: Boolean? = null
    private var votes = 0
    private var lastVote = -1L
    private const val NOTICE = 36201
    private fun reset() { paused = 0; stable = null; votes = 0; lastVote = -1 }
    @Synchronized fun route(address: String?) {
        if (route != address) {
            reset()
            auto.value = false
            armedRoute = null
            route = address
        }
    }
    @Synchronized fun arm(enable: Boolean) {
        reset()
        armedRoute = if (enable) route else null
        auto.value = enable && route != null && selected.value != 0
    }
    @Synchronized fun select(c: Context, id: Int) {
        arm(false)
        selected.value = id
        notifications(c,false)
    }
    @Synchronized fun notifications(c: Context, enable: Boolean) {
        notify.value = enable
        lastNotice = ""
        c.getSystemService(NotificationManager::class.java).cancel(NOTICE)
    }
    @Synchronized fun stop(c: Context) {
        route(null)
        select(c,0)
        tracks.clear()
        rows.value = emptyList()
        recording.value = false
    }
    @Synchronized fun record() {
        if (!recording.value) {
            log.clear()
            start = SystemClock.elapsedRealtime()
        }
        recording.value = !recording.value
    }
    private fun append(line: String) {
        if (log.size >= 1800) log.removeFirst()
        log.addLast(line)
    }
    @Synchronized fun mark(label: String) {
        if (recording.value) append("${SystemClock.elapsedRealtime()-start},MARK,${selected.value},,,,$label")
    }
    @Synchronized fun csv() = "ms,type,source,rssi,model,bytes2_to_10,event\n" +
        log.joinToString("\n") + "\n" + ConnectionTrace.history.value.joinToString("\n") {
            ",TRACE,,,,," + it.replace(',', ' ')
        }

    @Synchronized fun receive(c: Context, address: String, data: ByteArray, signal: Int, at: Long) {
        if (data.size < 27 || data[0].toInt()!=7 || data[1].toInt()!=25) return
        fun byte(i: Int) = data[i].toInt() and 255
        val model = (byte(3) shl 8) or byte(4)
        val name = when(model) {
            0x3620 -> "AirPods 5"
            0x3020 -> "AirPods 5 Wireless"
            else -> return
        }
        val now = SystemClock.elapsedRealtime()
        if (now-at !in 0L..15000L) return
        val key = "$model/$address"
        if (key !in tracks && tracks.size >= 16) {
            val old = tracks.entries.firstOrNull { it.value.id != selected.value } ?: return
            tracks.remove(old.key)
        }
        val tr = tracks.getOrPut(key) { Track(++sequence) }
        val prev = tr.row
        if (at <= tr.last) return
        if (at - tr.last > 15000) {
            tr.signal.clear()
            tr.candidate = null
            tr.streak = 0
            if (selected.value == tr.id) arm(false)
        }
        tr.last = at
        if (recording.value && selected.value == tr.id && at >= start) {
            val raw = (2..10).joinToString(" ") { "%02X".format(byte(it)) }
            append("${at-start},BLE,${tr.id},$signal,${model.toString(16)},$raw,")
        }
        tr.signal.addLast(signal)
        if (tr.signal.size>9) tr.signal.removeFirst()
        val status = byte(5)
        val reversed = status and 32 == 0
        val inCase = status and 64 != 0
        val both = status and 4 != 0
        val reliable = inCase || both
        val lid = when {
            !reliable -> "—"
            byte(8) and 8 != 0 -> "closed"
            else -> "open"
        }
        val swap = reversed xor inCase
        val leftEar = status and (if (swap) 8 else 2) != 0
        val rightEar = status and (if (swap) 2 else 8) != 0
        val ears = when {
            both -> "—"
            leftEar && rightEar -> "L + R"
            leftEar -> "L"
            rightEar -> "R"
            else -> "—"
        }
        val low = byte(6) and 15
        val high = byte(6) shr 4
        fun level(n: Int, old: Reading?) = if (n <= 10) Reading(10*n,at) else old
        var case = prev?.case
        val candidate = byte(7) and 15
        if (candidate <= 10 && (reliable || status and 16 != 0)) {
            tr.streak = if (candidate == tr.candidate) tr.streak+1 else 1
            tr.candidate = candidate
            if (tr.streak >= 2 || case?.value == candidate*10) case = Reading(candidate*10,at)
        } else tr.streak = 0
        val row = Row(tr.id,name,tr.signal.sorted()[tr.signal.size/2],at,
            level(if (reversed) high else low,prev?.left),level(if (reversed) low else high,prev?.right),
            case,lid,ears,(prev?.count ?: 0)+1)
        tr.row = row
        rows.value = tracks.values.mapNotNull { it.row }.sortedByDescending { it.rssi }
        if (selected.value != tr.id) return
        if (BluetoothConnectionManager.aacpSocket?.isConnected == true) {
            arm(false)
            if (notify.value) notifications(c,false)
            return
        }
        if (notify.value) runCatching { notice(c,row) }
        if (auto.value && now-at < 2200) runCatching { playback(c,at,ears=="L + R") }
            .onFailure { arm(false); ConnectionTrace.add("Media control unavailable") }
    }

    private fun notice(c: Context, r: Row) {
        fun show(x: Reading?) = if (x != null && r.time-x.at < 15000) "${x.value}%" else "—"
        val text = "L ${show(r.left)}    R ${show(r.right)}    Case ${show(r.case)}"
        if (text == lastNotice && r.time-noticeAt < 10000) return
        noticeAt=r.time
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("h3_ble","BLE battery",NotificationManager.IMPORTANCE_LOW))
        val intent = c.packageManager.getLaunchIntentForPackage(c.packageName) ?: return
        val notice = Notification.Builder(c,"h3_ble").setSmallIcon(R.drawable.airpods)
            .setContentTitle("${r.model} · BLE estimate").setContentText(text)
            .setTimeoutAfter(20000L).setOnlyAlertOnce(true).setShowWhen(true)
            .setContentIntent(PendingIntent.getActivity(c, NOTICE,intent, PendingIntent.FLAG_IMMUTABLE))
            .build()
        manager.notify(NOTICE,notice)
        lastNotice = text
    }
    private fun playback(c: Context, t: Long, both: Boolean) {
        if (route == null || armedRoute != route || t-lastVote < 200) return
        lastVote = t
        val audio = c.getSystemService(AudioManager::class.java)
        if (audio.mode != AudioManager.MODE_NORMAL || !audio.isBluetoothA2dpOn) {
            reset()
            return
        }
        if (audio.isMusicActive && paused > 0 && t-paused > 1500) paused = 0
        if (stable == both) { votes = 0; return }
        if (++votes < 3) return
        votes = 0
        val before = stable
        stable = both
        if (before == null) return
        val key = when {
            !both && audio.isMusicActive -> KeyEvent.KEYCODE_MEDIA_PAUSE
            both && paused > 0 && t-paused in 1L..30000L && !audio.isMusicActive -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> { paused=0; return }
        }
        for (action in 0..1) audio.dispatchMediaKeyEvent(KeyEvent(action,key))
        paused = if (both) 0 else t
        ConnectionTrace.add(if (both) "BLE resume requested" else "BLE pause requested")
    }
}
