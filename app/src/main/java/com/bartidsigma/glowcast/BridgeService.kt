package com.bartidsigma.glowcast

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

fun pin(ctx: Context): String {
    val p = ctx.getSharedPreferences("bridge", Context.MODE_PRIVATE)
    return p.getString("pin", null) ?: (10000000 + SecureRandom().nextInt(90000000)).toString()
        .also { p.edit().putString("pin", it).apply() }
}

fun ips() = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
    .flatMap { it.inetAddresses.toList() }.filter { it is Inet4Address && it.isSiteLocalAddress }
    .joinToString("\n") { "http://${it.hostAddress}:8765" }

private class Server(val ctx: Context) : NanoHTTPD(8765) {
    private var fails = 0
    private var lockedUntil = 0L
    private fun reply(s: Response.Status, body: String, type: String = "application/json") =
        newFixedLengthResponse(s, "$type; charset=utf-8", body)

    override fun serve(s: IHTTPSession): Response {
        // Sama strona nie zawiera sekretów; każde API wymaga PIN-u w nagłówku
        if (s.uri == "/") return reply(Response.Status.OK,
            ctx.assets.open("index.html").bufferedReader().readText(), "text/html")
        synchronized(this) {
            // Blokada po 5 błędach utrudnia zgadywanie PIN-u
            if (System.currentTimeMillis() < lockedUntil) return reply(Response.Status.FORBIDDEN, "{}")
            if (s.headers["x-token"] != pin(ctx)) {
                if (++fails >= 5) { fails = 0; lockedUntil = System.currentTimeMillis() + 60_000 }
                return reply(Response.Status.UNAUTHORIZED, "{}")
            }
            fails = 0
        }
        return try {
            val buttons = runBlocking { load(ctx) } // NanoHTTPD ma własne wątki, UI nie zamarznie
            when (s.uri) {
                "/status" -> reply(Response.Status.OK, """{"running":true}""")
                "/buttons" -> reply(Response.Status.OK, toJson(buttons))
                "/send" -> {
                    val files = HashMap<String, String>()
                    s.parseBody(files)
                    val id = JSONObject(files["postData"] ?: "{}").optString("button")
                    val b = buttons.find { it.id == id }
                    if (s.method != Method.POST || b == null) reply(Response.Status.BAD_REQUEST, "{}")
                    else reply(Response.Status.OK, JSONObject().put("result", send(ctx, b)).toString())
                }
                else -> reply(Response.Status.NOT_FOUND, "{}")
            }
        } catch (e: Exception) { reply(Response.Status.INTERNAL_ERROR, "{}") }
    }
}

class BridgeService : Service() {
    private var server: Server? = null
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("bridge", "Most IR", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, BridgeService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        // Android zabija usługi w tle; widoczne powiadomienie mówi mu (i Tobie), że ta ma działać
        val n = NotificationCompat.Builder(this, "bridge").setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("GlowCast: most IR działa").addAction(0, "Zatrzymaj", stop).build()
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (server == null) {
            try { server = Server(applicationContext).also { it.start() } }
            catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
            // Przy zgaszonym ekranie CPU może zasnąć; blokada trwa tylko, gdy most działa
            lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glowcast:bridge").also { it.acquire() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop(); lock?.takeIf { it.isHeld }?.release()
    }
}
