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
        val window = CandidateWindow()
        val signal = ArrayDeque<Int>()
        var row: Row? = null
        var candidate: Int? = null
        var streak = 0
        var last = -1L
    }
    val rows = MutableStateFlow<List<Row>>(emptyList())
    val selected = MutableStateFlow(0)
    val linked = MutableStateFlow(0)
    val cpuHeld = MutableStateFlow(false)
    val darkPackets = MutableStateFlow(0)
    private val sources = WearSources()
    @Synchronized fun needsCpu() = auto.value && route != null && route == armedRoute
    @Synchronized fun link(id: Int) {
        linked.value = id
        reset()
        report(if (id == 0) "Второй сигнал отключён" else "Два сигнала · надень оба наушника")
    }
    val auto = MutableStateFlow(false)
    val notify = MutableStateFlow(false)
    val recording = MutableStateFlow(false)
    private val tracks = linkedMapOf<String, Track>()
    private val log = ArrayDeque<String>()
    private var routeSince = 0L
    private var cycles = 0
    private val changes = ArrayDeque<String>()
    private var switches = 0
    private var sequence = 0
    private var start = 0L
    private var route: String? = null
    private var armedRoute: String? = null
    private var lastNotice = ""
    private var noticeAt = 0L
    private val pause = PauseWindow()
    val manualStatus = MutableStateFlow("")
    private val gate = WearGate()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    val status = MutableStateFlow("Автопауза выключена")
    val scan = MutableStateFlow("Ожидание запуска BLE")
    val timing = MutableStateFlow("")
    private var command = 0L
    private var lastWear = -1L
    private var lastPacket = -1L
    private const val NOTICE = 36201
    private fun report(message: String) {
        status.value = message
        ConnectionTrace.add(message)
    }
    private fun reset() {
        command++
        pause.clear()
        sources.clear()
        gate.reset()
    }
    @Synchronized fun route(address: String?) {
        if (route == address) return
        routeSince = SystemClock.elapsedRealtime()
        linked.value = 0
        route = address
        if (!auto.value) return
        reset()
        when {
            address == null -> report("Ожидание · нет аудиоподключения")
            address == armedRoute -> report("Жду оба наушника в ушах")
            else -> {
                armedRoute = null
                auto.value = false
                report("Автопауза выключена · другое аудиоустройство")
            }
        }
    }
    @Synchronized fun arm(enable: Boolean) {
        reset()
        darkPackets.value = 0
        cycles = 0
        armedRoute = if (enable) route else null
        auto.value = enable && route != null && selected.value != 0
        if (auto.value) {
            val cached = rows.value.find { it.id == selected.value }
            if (cached != null && SystemClock.elapsedRealtime()-cached.time < 15000)
                gate.reset(cached.ears == "L + R")
            report(if (gate.baseline == true) "Готово · оба в ушах" else "Жду оба наушника в ушах")
        } else report(if (enable) "Нет аудиопрофиля AirPods · нажми Retry connection" else "Автопауза выключена")
    }
    @Synchronized fun select(c: Context, id: Int) {
        arm(false)
        timing.value = ""
        lastPacket = -1L
        manualStatus.value = ""
        changes.clear()
        switches = 0
        linked.value = 0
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

    @Synchronized fun receive(c: Context, address: String, data: ByteArray, signal: Int, at: Long, batchSize: Int = 1, newest: Boolean = true, direct: Boolean = false) {
        if (data.size < 27 || data[0].toInt()!=7 || data[1].toInt()!=25) return
        fun byte(i: Int) = data[i].toInt() and 255
        val model = (byte(3) shl 8) or byte(4)
        val name = when(model) {
            0x3620 -> "AirPods 5"
            0x3020 -> "AirPods 5 Wireless"
            else -> {
                scan.value = "Другой код модели · 0x${model.toString(16)}"
                return
            }
        }
        val now = SystemClock.elapsedRealtime()
        if (now-at !in 0L..15000L) {
            scan.value = "Пакет $name · возраст ${now-at} мс вне диапазона"
            return
        }
        scan.value = "Получен сигнал $name"
        val key = "$model/$address"
        if (key !in tracks && tracks.size >= 16) {
            val old = tracks.entries.firstOrNull { it.value.id != selected.value && it.value.id != linked.value } ?: return
            tracks.remove(old.key)
        }
        val candidateTrack = tracks.getOrPut(key) { Track(++sequence) }
        var tr = candidateTrack
        val prior = tracks.entries.find { it.value.id == selected.value }
        val old = prior?.value?.row
        val first = candidateTrack.row
        val partner = tracks.values.find { it.id == linked.value }
        if (partner != null && old != null && at-partner.last > 15000 && at-old.time <= 15000 &&
            candidateTrack !== partner) link(0)
        val late = old != null && at-old.time > 45000
        val delta = if (late) 10 else 14
        val ready = old != null && candidateTrack.id != old.id &&
            candidateTrack.window.ready(at, old.time)
        // A matching broadcast is a heuristic, never proof of identity.
        if (auto.value && route != null && armedRoute == route && newest &&
            (linked.value == 0 || (old != null && at-old.time > 15000)) &&
            prior != null && old != null && first != null && old.id != first.id &&
            old.model == name && old.time >= routeSince && now-at <= 3000 &&
            ready && first.time > old.time &&
            at-first.time in 1L..15000L && signal >= (if (late) -65 else -75) &&
            kotlin.math.abs(signal-old.rssi) <= delta && kotlin.math.abs(first.rssi-old.rssi) <= delta &&
            tracks.values.none { other -> other.id != old.id && other !== candidateTrack &&
                other.row?.model == name && other.last >= at-15000 }) {
            fun matches(l: Int?, r: Int?): Boolean {
                val a = old.left ?: return false
                val b = old.right ?: return false
                if (l == null || r == null || old.time-minOf(a.at,b.at)>45000) return false
                return kotlin.math.abs(minOf(l,r)-minOf(a.value,b.value)) <= 10 &&
                    kotlin.math.abs(maxOf(l,r)-maxOf(a.value,b.value)) <= 10
            }
            val lo = byte(6) and 15
            val hi = byte(6) shr 4
            if (lo <= 10 && hi <= 10 && matches(lo*10,hi*10) &&
                matches(first.left?.value,first.right?.value)) {
                if (linked.value != 0) link(0)
                if (late) {
                    reset()
                    report("Сигнал восстановлен · жду оба наушника")
                }
                tr = prior.value
                tracks.remove(prior.key)
                tracks[key] = tr
                switches++
                ConnectionTrace.add("BLE probable address change #${first.id} -> #${old.id}, gap ${at-old.time} ms")
            }
        }
        val prev = tr.row
        if (at <= tr.last) return
        if (at - tr.last > 15000) {
            tr.signal.clear()
            tr.candidate = null
            tr.streak = 0
            // A quiet BLE interval must not disarm the selected source.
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
        val ears = wearLabel(status)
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
        if (selected.value != tr.id && linked.value != tr.id) return
        if (newest && auto.value && !c.getSystemService(android.os.PowerManager::class.java).isInteractive)
            darkPackets.value++
        if (prev?.ears != ears || changes.isEmpty()) {
            if (changes.size >= 5) changes.removeFirst()
            val item = "#${tr.id} ${ears.replace(" + ","")} (${status.toString(16)}${if (!newest) "*" else if (now-at>3000) "!" else ""})"
            changes.addLast(item)
            ConnectionTrace.add("Wear #${tr.id} $item age=${now-at} ms")
        }
        if (!newest) return
        if (BluetoothConnectionManager.aacpSocket?.isConnected == true) {
            if (auto.value) { arm(false); report("BLE-автопауза выключена · подключён AACP") }
            if (notify.value) notifications(c,false)
            return
        }
        if (notify.value && selected.value == tr.id) runCatching { notice(c,row) }
        val interval = if (lastPacket < 0 || at < lastPacket) "—" else "${at-lastPacket} мс"
        lastPacket = maxOf(lastPacket,at)
        timing.value = "Интервал $interval · доставка ${now-at} мс · ${if (direct) "прямой" else "пачка $batchSize"} · циклов $cycles · смен адреса $switches\nВ ушах: ${changes.joinToString(" → ")}"
        if (!auto.value || route == null || route != armedRoute) return
        if (now-at > 3000) {
            report("Устаревший пакет: ${now-at} мс")
            return
        }
        if (at < lastWear) return
        lastWear = at
        val bothWorn = sources.update(tr.id, ears == "L + R")
        if (HyperBle.status.value.startsWith("Сигнал восстановлен") || HyperBle.status.value.startsWith("Устаревший пакет") ||
            HyperBle.status.value == "Переход устарел") {
            report(if (bothWorn) "Готово · оба в ушах" else "Свежий сигнал · $ears")
        }
        val ticket = gate.observe(bothWorn)
        if (ticket != null) {
            val wait = if (bothWorn) 400L else 220L
            ConnectionTrace.add("Wear transition: $ears, delay ${wait}ms")
            handler.postDelayed({ settle(c.applicationContext, ticket, at) }, wait)
        } else if (bothWorn && gate.baseline == true &&
            HyperBle.status.value == "Жду оба наушника в ушах") report("Готово · оба в ушах")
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
    @Synchronized private fun settle(c: Context, ticket: Long, at: Long) {
        val both = gate.settle(ticket) ?: return
        if (!auto.value || armedRoute == null || armedRoute != route ||
            BluetoothConnectionManager.aacpSocket?.isConnected == true) return
        if (SystemClock.elapsedRealtime()-at > 4500) {
            gate.reset(!both)
            report("Переход устарел")
            return
        }
        dispatch(c,both,false)
    }
    @Synchronized fun testMedia(c: Context, play: Boolean) {
        reset()
        if (auto.value) {
            val row = rows.value.find { it.id == selected.value }
            if (row != null && SystemClock.elapsedRealtime()-row.time < 15000)
                gate.reset(row.ears == "L + R")
            report("После теста · ожидаю новый цикл")
        }
        dispatch(c.applicationContext,play,true)
    }
    private fun dispatch(c: Context, play: Boolean, test: Boolean) {
        val am = c.getSystemService(AudioManager::class.java)
        val now = SystemClock.elapsedRealtime()
        fun result(message: String) {
            if (!test) report(message) else {
                manualStatus.value = message
                ConnectionTrace.add(message)
            }
        }
        if (am.mode != AudioManager.MODE_NORMAL) {
            pause.clear()
            result("Команда пропущена · режим аудио ${am.mode}")
            return
        }
        if (play && !test && !pause.consume(now,am.isMusicActive)) {
            report(if (am.isMusicActive) "Оба в ушах · музыка уже играет" else "Оба в ушах · нет подтверждённой автопаузы")
            return
        }
        val seq = ++command
        pause.clear()
        if (!test) {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            if (outputs.size != 1 || (outputs[0].address.isNotBlank() &&
                    outputs[0].address != "02:00:00:00:00:00" && !outputs[0].address.equals(route,true))) {
                report("Нет однозначного выхода AirPods · A2DP: ${outputs.size}")
                return
            }
            if (!play && !am.isMusicActive) {
                report("Android не видит активного воспроизведения")
                return
            }
        }
        val key = if (play) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
        val label = (if (test) "Тест · " else "") + if (play) "Возврат" else "Пауза"
        try {
            for (action in 0..1) am.dispatchMediaKeyEvent(KeyEvent(action,key))
            if (!play && !test) pause.request(now)
            result("$label · команда отправлена")
            fun verify(step: Int) {
                handler.postDelayed({
                    synchronized(this) {
                        if (command == seq) {
                            val active = am.isMusicActive
                            val time = SystemClock.elapsedRealtime()
                            val ok = if (!play && !test) pause.check(time,active) else active == play
                            when {
                                ok && play && !test -> {
                                    pause.clear()
                                    gate.playbackConfirmed()
                                    cycles++
                                    result("Цикл $cycles завершён · готов к следующей паузе")
                                }
                                ok -> result(if (!test && !play) "Автопауза · жду L + R до 30 с"
                                    else "$label · аудио в ожидаемом состоянии")
                                step < 6 -> verify(step+1)
                                else -> {
                                    pause.clear()
                                    result("$label · Android не подтвердил за ${time-now} мс")
                                }
                            }
                        }
                    }
                }, 350L)
            }
            verify(1)
        } catch (e: RuntimeException) {
            pause.clear()
            result("$label · ${e.javaClass.simpleName}")
        }
    }
}
