package me.kavishdevar.librepods.presentation.screens

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.bluetooth.HyperBle
import me.kavishdevar.librepods.services.ServiceManager

@Composable
internal fun HyperPanel(troubleshoot: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val rows by HyperBle.rows.collectAsState()
    val selected by HyperBle.selected.collectAsState()
    val manual by HyperBle.manualStatus.collectAsState()
    val status by HyperBle.status.collectAsState()
    val scan by HyperBle.scan.collectAsState()
    val timing by HyperBle.timing.collectAsState()
    val linked by HyperBle.linked.collectAsState()
    val cpu by HyperBle.cpuHeld.collectAsState()
    val dark by HyperBle.darkPackets.collectAsState()
    val auto by HyperBle.auto.collectAsState()
    val notify by HyperBle.notify.collectAsState()
    val recording by HyperBle.recording.collectAsState()
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now=SystemClock.elapsedRealtime(); delay(1000) } }
    val nearby = rows.filter { now-it.time <= 15000 }
    val current = if (selected==0) nearby.singleOrNull() else rows.find { it.id==selected }
    val live = current != null && now-current.time <= 15000
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    fun age(time: Long): String {
        val s=(now-time).coerceAtLeast(0)/1000
        return if (s<60) "${s}с" else "${s/60}мин"
    }
    fun toast(message: String) = Toast.makeText(ctx,message,Toast.LENGTH_SHORT).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) runCatching {
            requireNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(HyperBle.csv()) }
        }.onSuccess { toast("CSV сохранён") }.onFailure { toast("Ошибка сохранения") }
    }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(if (live) "BLE  ·  H3.8" else "Офлайн  ·  H3.8", style=type.labelLarge,color=colors.primary)
        Text(current?.model ?: "AirPods 5",style=type.headlineMedium,color=colors.onSurface)
        if (current != null) {
            Text("Источник #${current.id}  ·  ${current.rssi} dBm  ·  ${age(current.time)} назад",style=type.bodySmall)
            Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=colors.secondaryContainer)) {
                Row(Modifier.fillMaxWidth().padding(vertical=18.dp)) {
                    listOf("Левый" to current.left,"Правый" to current.right,"Кейс" to current.case).forEach { (label,x) ->
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(label,style=type.labelLarge)
                            Text(x?.let { "${it.value}%" } ?: "—",style=type.headlineSmall)
                            Text(x?.let { age(it.at)+" назад" } ?: "нет данных",style=type.bodySmall)
                        }
                    }
                }
            }
            if (live) Text("В ушах  ${current.ears}   ·   Крышка  ${when(current.lid){"open"->"открыта";"closed"->"закрыта";else->"—"}}")
            Text("Оценка с шагом 10%. Принадлежность сигнала не подтверждена.",style=type.bodySmall)
        }
        if (!live) Text(if (nearby.isEmpty()) "Открой кейс рядом с телефоном. Для сканирования нужен доступ к Bluetooth." else "Выбери источник ниже.")
        if (!live || troubleshoot == null) {
            var restart by remember { mutableStateOf(-15000L) }
            Text(scan,style=type.bodySmall)
            OutlinedButton(enabled=now-restart>=15000L,onClick={
                val svc = ServiceManager.getService()
                if (svc == null) toast("Служба не запущена · открой приложение заново")
                else {
                    restart=now
                    svc.restartDiscovery()
                }
            }) { Text(if (now-restart<15000L) "Проверка BLE…" else "Перезапустить поиск BLE") }
        }
        if (auto) {
            Text("CPU: ${if (cpu) "активен" else "ожидание"} · пакетов с погашенным экраном: $dark",style=type.bodySmall)
            TextButton(onClick={
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${ctx.packageName}"))) }
            }) { Text("Настройки приложения · батарея") }
            if (linked != 0) TextButton(onClick={HyperBle.link(0)}) { Text("Отвязать сигнал #$linked") }
        }
        nearby.forEach { r ->
            if (auto && live && linked == 0 && r.id != selected && r.model == current?.model) {
                OutlinedButton(onClick={HyperBle.link(r.id)}) { Text("Связать #${r.id} · ${r.ears} как вторую часть пары") }
            }
            if (r.id != selected) OutlinedButton(onClick={HyperBle.select(ctx,r.id)},enabled=!recording) {
                Text("Выбрать #${r.id} · ${r.model} · ${r.rssi} dBm")
            }
        }
        if (selected != 0) {
            TextButton(onClick={HyperBle.select(ctx,0)},enabled=!recording) { Text("Снять выбор #$selected") }
            Column {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Заряд в уведомлениях",Modifier.weight(1f))
                    Switch(checked=notify,onCheckedChange={HyperBle.notifications(ctx,it)})
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Автопауза и возврат · тест",Modifier.weight(1f))
                    Switch(checked=auto,onCheckedChange={
                        HyperBle.arm(it)
                        if (it && !HyperBle.auto.value) toast("Подключи AirPods для музыки и нажми Retry connection")
                    })
                }
                Text(status, color=colors.primary, style=type.bodyMedium)
                if (timing.isNotBlank()) Text(timing,style=type.bodySmall)
                if (!live) Text("Сигнал устарел · ожидаю тот же источник",style=type.bodySmall)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={HyperBle.testMedia(ctx,false)}) { Text("Тест паузы") }
                    OutlinedButton(onClick={HyperBle.testMedia(ctx,true)}) { Text("Тест Play") }
                }
                if (manual.isNotBlank()) Text(manual,style=type.bodySmall)
                Text("При автопаузе приложение ищет продолжение сигнала по модели, заряду и силе сигнала. Возможна ошибка выбора. Для автопаузы сначала надень оба наушника.",style=type.bodySmall)
            }
        }
        if (troubleshoot != null) {
            Button(onClick=troubleshoot,modifier=Modifier.fillMaxWidth()) { Text("Troubleshooting · диагностика") }
        } else {
            Row {
                Button(onClick={HyperBle.record()},enabled=recording || (selected!=0 && live)) {
                    Text(if (recording) "Стоп" else "Запись BLE")
                }
                TextButton(onClick={save.launch("LibrePods-H3.csv")}) { Text("Экспорт CSV") }
            }
            if (recording) {
                listOf("Открыл" to "Закрыл","Снял L" to "Снял R","Надел L" to "Надел R","В кейс" to "Зарядка").forEach { pair ->
                    Row { for (tag in pair.toList()) TextButton(onClick={ HyperBle.mark(tag); toast(tag) }) { Text(tag) } }
                }
            } else Text("Для записи выбери источник. В памяти хранятся последние 1800 событий сеанса без Bluetooth-адресов.",style=type.bodySmall)
        }
    }
}

@Composable
internal fun HyperHome(top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, open: ()->Unit) {
    Column(Modifier.fillMaxSize().padding(top=top,bottom=bottom).verticalScroll(rememberScrollState()).padding(horizontal=8.dp)) {
        HyperPanel(open)
    }
}
