package com.bartidsigma.glowcast

import android.content.Context
import android.hardware.ConsumerIrManager
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class Btn(val id: String, val label: String, val protocol: String = "NEC",
    val address: String = "00FF", val command: String = "00", val raw: String = "", val repeats: Int = 0)

/** NEC: nadajnik miga 38 kHz. Tablica to na przemian czas świecenia i przerwy w mikrosekundach. */
fun nec(address: Int, command: Int): IntArray {
    val out = mutableListOf(9000, 4500) // nagłówek: odbiornik ustawia czułość i rozpoznaje początek
    // Adres 00FF wysyłamy jako bajty 00, FF. Po komendzie idzie jej negacja (kontrola błędów).
    for (byte in listOf(address shr 8, address, command, command.inv()))
        for (bit in 0..7) { // w NEC najmłodszy bit leci pierwszy
            out += 560
            out += if ((byte shr bit) and 1 == 1) 1690 else 560 // bit koduje długość przerwy
        }
    out += 560 // końcowy impuls zamyka ostatnią przerwę
    return out.toIntArray()
}

fun send(ctx: Context, b: Btn): String = try {
    val ir = ctx.getSystemService(ConsumerIrManager::class.java)
    if (ir?.hasIrEmitter() != true) "Ten telefon nie ma IR" else {
        val pattern = if (b.protocol == "RAW")
            b.raw.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.map { it.toInt() }.toIntArray()
        else nec(b.address.toInt(16), b.command.toInt(16))
        require(pattern.isNotEmpty() && pattern.all { it > 0 }) { "pusta lub błędna tablica" }
        // synchronized: dwa żądania HTTP naraz nie mogą mieszać sygnałów
        synchronized(ir) {
            ir.transmit(38000, pattern)
            repeat(b.repeats.coerceIn(0, 10)) {
                Thread.sleep(40)
                // Powtórzenie NEC to krótka ramka; dla RAW wysyłamy całość jeszcze raz
                ir.transmit(38000, if (b.protocol == "NEC") intArrayOf(9000, 2250, 560) else pattern)
            }
        }
        "OK"
    }
} catch (e: Exception) { "Błąd: ${e.message}" }

// Zgadywane kody pilota RGB. Lampki 2Kool mogą używać innych!
fun defaults() = listOf(
    "on" to "Włącz" to "40", "off" to "Wyłącz" to "41", "up" to "Jasność +" to "5C", "down" to "Jasność −" to "5D",
    "red" to "Czerwony" to "58", "green" to "Zielony" to "59", "blue" to "Niebieski" to "45", "white" to "Biały" to "44",
    "flash" to "Flash" to "0B", "fade" to "Fade" to "07", "smooth" to "Smooth" to "0F",
    "faster" to "Szybciej" to "17", "slower" to "Wolniej" to "13",
).map { (n, c) -> Btn(n.first, n.second, command = c) }

fun toJson(list: List<Btn>) = JSONArray(list.map {
    JSONObject().put("id", it.id).put("label", it.label).put("protocol", it.protocol)
        .put("address", it.address).put("command", it.command).put("raw", it.raw).put("repeats", it.repeats)
}).toString(2)

fun fromJson(s: String): List<Btn> = JSONArray(s).let { a ->
    List(a.length()) { i -> a.getJSONObject(i).run {
        Btn(getString("id"), getString("label"), optString("protocol", "NEC"), optString("address", "00FF"),
            optString("command", "00"), optString("raw"), optInt("repeats"))
    } }
}

private val Context.store by preferencesDataStore("codes")
private val KEY = stringPreferencesKey("buttons")
suspend fun load(ctx: Context) = ctx.store.data.first()[KEY]?.let(::fromJson) ?: defaults()
suspend fun save(ctx: Context, list: List<Btn>) { ctx.store.edit { it[KEY] = toJson(list) } }
