package com.bartidsigma.glowcast

import android.content.Intent
import android.hardware.ConsumerIrManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val hasIr = getSystemService(ConsumerIrManager::class.java)?.hasIrEmitter() == true
        setContent { MaterialTheme(darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App(hasIr) } } }
    }

    @Composable
    fun App(hasIr: Boolean) {
        var buttons by remember { mutableStateOf(emptyList<Btn>()) }
        var editMode by remember { mutableStateOf(false) }
        var edited by remember { mutableStateOf<Btn?>(null) }
        var json by remember { mutableStateOf<String?>(null) }
        var msg by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        fun update(list: List<Btn>) { buttons = list; scope.launch { save(this@MainActivity, list) } }
        LaunchedEffect(Unit) { buttons = load(this@MainActivity) }

        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("GlowCast", style = MaterialTheme.typography.headlineMedium)
            if (!hasIr) Text("Ten telefon nie ma nadajnika IR, więc nie steruje lampkami. " +
                "Zainstaluj aplikację na telefonie z IR i uruchom tam most.")
            Row { Switch(editMode, { editMode = it }); Text("  Edycja kodów") }
            buttons.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { b ->
                        Button({ if (editMode) { edited = b } else { msg = send(this@MainActivity, b) } },
                            Modifier.weight(1f), enabled = editMode || hasIr) { Text(b.label) }
                    }
                }
            }
            Text(msg)
            OutlinedButton({ json = toJson(buttons) }) { Text("Eksport / import JSON") }
            if (hasIr) {
                Button({ startForegroundService(Intent(this@MainActivity, BridgeService::class.java)) }) { Text("Uruchom most IR") }
                OutlinedButton({ stopService(Intent(this@MainActivity, BridgeService::class.java)) }) { Text("Zatrzymaj most") }
                Text("Adres:\n${ips()}\nPIN: ${pin(this@MainActivity)}")
            }
        }

        edited?.let { start ->
            var b by remember(start.id) { mutableStateOf(start) }
            @Composable fun field(label: String, value: String, set: (String) -> Unit) =
                OutlinedTextField(value, set, label = { Text(label) })
            fun commit() = update(buttons.map { if (it.id == b.id) b else it })
            AlertDialog(onDismissRequest = { edited = null },
                title = { Text(b.label) },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    field("Protokół: NEC lub RAW", b.protocol) { b = b.copy(protocol = it.trim().uppercase()) }
                    field("Adres (hex)", b.address) { b = b.copy(address = it.trim()) }
                    field("Komenda (hex)", b.command) { b = b.copy(command = it.trim()) }
                    field("RAW (µs po przecinku)", b.raw) { b = b.copy(raw = it) }
                    field("Powtórzenia", b.repeats.toString()) { b = b.copy(repeats = it.toIntOrNull() ?: 0) }
                    Button({ msg = send(this@MainActivity, b) }) { Text("Test") }
                    // Szukanie kodów: kolejne komendy po jednej, aż lampka zareaguje
                    OutlinedButton({
                        val next = ((b.command.toIntOrNull(16) ?: 0) + 1) and 0xFF
                        b = b.copy(command = "%02X".format(next)); msg = send(this@MainActivity, b)
                    }) { Text("Następny kod i test") }
                    Text(msg)
                } },
                confirmButton = { TextButton({ commit(); edited = null }) { Text("Zapisz") } },
                dismissButton = { TextButton({ edited = null }) { Text("Anuluj") } })
        }

        json?.let { text ->
            AlertDialog(onDismissRequest = { json = null },
                text = { OutlinedTextField(text, { json = it }, Modifier.height(360.dp)) },
                confirmButton = { TextButton({
                    runCatching { fromJson(text) }.onSuccess { update(it); json = null }
                        .onFailure { msg = "Zły JSON"; json = null }
                }) { Text("Importuj") } },
                dismissButton = { TextButton({ json = null }) { Text("Zamknij") } })
        }
    }
}
