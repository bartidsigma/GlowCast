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
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val hasIr = getSystemService(ConsumerIrManager::class.java)?.hasIrEmitter() == true
        setContent { MaterialTheme(darkColorScheme(primary = Color(0xFF9F8CFF), background = Color(0xFF0D0B1A),
            surface = Color(0xFF0D0B1A), secondaryContainer = Color(0xFF302A52))) { Surface(Modifier.fillMaxSize()) { App(hasIr) } } }
    }

    @Composable
    fun App(hasIr: Boolean) {
        var buttons by remember { mutableStateOf(emptyList<Btn>()) }
        var editMode by remember { mutableStateOf(false) }
        var edited by remember { mutableStateOf<Btn?>(null) }
        var json by remember { mutableStateOf<String?>(null) }
        var msg by remember { mutableStateOf("") }
        var glow by remember { mutableStateOf(Color(0xFF7C5CFF)) }
        val colors = listOf("red" to Color(0xFFFF4D5E), "green" to Color(0xFF3DDC84),
            "blue" to Color(0xFF3D7BFF), "white" to Color(0xFFF5F5FF))
        val scope = rememberCoroutineScope()
        fun update(list: List<Btn>) { buttons = list; scope.launch { save(this@MainActivity, list) } }
        LaunchedEffect(Unit) { buttons = load(this@MainActivity) }

        // Jedna akcja dla wszystkich przycisków: w edycji otwiera edytor, inaczej wysyła kod
        fun tap(b: Btn) {
            if (editMode) { edited = b; return }
            msg = send(this@MainActivity, b)
            if (msg == "OK") colors[b.id]?.let { glow = it } // poświata pokazuje ostatni kolor
        }
        val on = editMode || hasIr
        fun find(id: String) = buttons.find { it.id == id }

        // Funkcja rysuje rząd z listy id, więc układ pilota opisujemy danymi, nie kopiując kodu
        @Composable fun keys(vararg ids: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ids.mapNotNull(::find).forEach { b ->
                FilledTonalButton({ tap(b) }, Modifier.weight(1f).height(56.dp), enabled = on,
                    shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(4.dp)) { Text(b.label, maxLines = 1) }
            }
        }
        @Composable fun panel(title: String, body: @Composable ColumnScope.() -> Unit) =
            Column(Modifier.fillMaxWidth().background(Color(0xFF1B1830), RoundedCornerShape(24.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                body()
            }

        // Gradient animuje się po zmianie koloru, co potwierdza wysłanie polecenia
        val halo by animateColorAsState(glow, label = "halo")
        Column(Modifier.background(Brush.verticalGradient(listOf(halo.copy(alpha = .35f), Color.Transparent), endY = 700f))
            .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GlowCast", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold)
                FilterChip(editMode, { editMode = !editMode }, { Text("Edycja kodów") })
            }
            if (!hasIr) Text("Ten telefon nie ma IR. Zainstaluj GlowCast na telefonie z IR i uruchom tam most.")
            if (msg.isNotEmpty()) Text(if (msg == "OK") "Wysłano" else msg, color = MaterialTheme.colorScheme.primary)
            panel("Zasilanie i jasność") { keys("on", "off"); keys("down", "up") }
            panel("Kolor") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    colors.forEach { (id, c) -> find(id)?.let { b ->
                        Button({ tap(b) }, Modifier.size(60.dp).semantics { contentDescription = b.label },
                            enabled = on, shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = c,
                                disabledContainerColor = c.copy(alpha = .3f))) {}
                    } }
                }
            }
            panel("Efekty") { keys("flash", "fade", "smooth"); keys("slower", "faster") }
            // Przyciski dodane przez JSON też muszą być widoczne
            val extra = buttons.filter { x -> defaults().none { it.id == x.id } }
            if (extra.isNotEmpty()) panel("Własne") {
                extra.chunked(2).forEach { row -> keys(*row.map { it.id }.toTypedArray()) }
            }
            if (hasIr) panel("Sterowanie z komputera") {
                Text("${ips()}\nPIN: ${pin(this@MainActivity)}")
                Button({ startForegroundService(Intent(this@MainActivity, BridgeService::class.java)) },
                    Modifier.fillMaxWidth()) { Text("Uruchom most") }
                OutlinedButton({ stopService(Intent(this@MainActivity, BridgeService::class.java)) },
                    Modifier.fillMaxWidth()) { Text("Zatrzymaj most") }
            }
            TextButton({ json = toJson(buttons) }) { Text("Eksport / import JSON") }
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
