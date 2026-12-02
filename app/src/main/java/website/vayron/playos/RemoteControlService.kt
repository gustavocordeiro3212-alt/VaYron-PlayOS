package website.vayron.playos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Executors

class RemoteControlService : Service() {
    companion object { const val PORT = 8765; private const val CHANNEL = "playos_remote" }
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private val workers = Executors.newCachedThreadPool()

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "VaYron PlayOS", NotificationManager.IMPORTANCE_LOW))
        }
        val note = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL).setContentTitle("VaYron PlayOS ativo")
                .setContentText("Servidor remoto aguardando conexão")
                .setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setContentTitle("VaYron PlayOS ativo")
                .setContentText("Servidor remoto aguardando conexão")
                .setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build()
        }
        startForeground(41, note)
        val pin = (100000 + SecureRandom().nextInt(900000)).toString()
        getSharedPreferences("playos", MODE_PRIVATE).edit().putString("host_pin", pin).apply()
        running = true
        Thread { listen() }.start()
    }

    private fun listen() {
        try {
            server = ServerSocket(PORT)
            while (running) {
                val socket = server?.accept() ?: break
                workers.execute { handle(socket) }
            }
        } catch (_: Exception) { }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 5000
                val input = BufferedInputStream(client.getInputStream())
                val headers = ByteArrayOutputStream()
                var matched = 0
                while (headers.size() < 8192) {
                    val b = input.read()
                    if (b < 0) return
                    headers.write(b)
                    matched = when {
                        matched == 0 && b == 13 -> 1
                        matched == 1 && b == 10 -> 2
                        matched == 2 && b == 13 -> 3
                        matched == 3 && b == 10 -> 4
                        b == 13 -> 1
                        else -> 0
                    }
                    if (matched == 4) break
                }
                val lines = headers.toString("UTF-8").split("\r\n")
                val request = lines.firstOrNull()?.split(" ") ?: return
                val method = request.getOrNull(0) ?: return
                val path = request.getOrNull(1) ?: return
                val auth = lines.firstOrNull { it.startsWith("Authorization:", true) }
                    ?.substringAfter(":")?.trim()?.removePrefix("Bearer ")

                if (method == "GET" && path == "/frame") {
                    if (!authorized(auth)) {
                        writeResponse(client, "403 Forbidden", "application/json", "{\"ok\":false,\"error\":\"Não autorizado\"}".toByteArray())
                        return
                    }
                    val frame = ScreenCaptureService.latestFrame
                    if (!ScreenCaptureService.capturing || frame == null) {
                        writeResponse(client, "503 Service Unavailable", "application/json", "{\"ok\":false,\"error\":\"Espelhamento não iniciado no A51\"}".toByteArray())
                    } else {
                        writeResponse(client, "200 OK", "image/jpeg", frame)
                    }
                    return
                }

                val length = lines.firstOrNull { it.startsWith("Content-Length:", true) }
                    ?.substringAfter(":")?.trim()?.toIntOrNull()?.coerceIn(0, 16000) ?: 0
                val bytes = ByteArray(length)
                var offset = 0
                while (offset < length) {
                    val n = input.read(bytes, offset, length - offset)
                    if (n <= 0) break
                    offset += n
                }
                val body = if (offset > 0) JSONObject(String(bytes, 0, offset, Charsets.UTF_8)) else JSONObject()
                val result = when (path) {
                    "/pair" -> pair(body)
                    "/action" -> action(body, auth)
                    "/status" -> JSONObject().put("ok", true).put("name", "VaYron PlayOS")
                    else -> JSONObject().put("ok", false).put("error", "Endpoint não encontrado")
                }
                val ok = result.optBoolean("ok")
                writeResponse(client, if (ok) "200 OK" else "403 Forbidden", "application/json; charset=utf-8", result.toString().toByteArray(Charsets.UTF_8))
            } catch (_: Exception) {
                try { writeResponse(client, "400 Bad Request", "application/json", ByteArray(0)) } catch (_: Exception) { }
            }
        }
    }

    private fun writeResponse(socket: Socket, status: String, type: String, payload: ByteArray) {
        val output = socket.getOutputStream()
        val header = "HTTP/1.1 " + status + "\r\nContent-Type: " + type +
            "\r\nContent-Length: " + payload.size + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(payload)
        output.flush()
    }

    private fun authorized(auth: String?): Boolean {
        val expected = getSharedPreferences("playos", MODE_PRIVATE).getString("paired_token", null)
        return expected != null && auth == expected
    }

    private fun pair(body: JSONObject): JSONObject {
        val expected = getSharedPreferences("playos", MODE_PRIVATE).getString("host_pin", null)
        if (expected == null || body.optString("pin") != expected) return JSONObject().put("ok", false).put("error", "PIN incorreto")
        val token = UUID.randomUUID().toString()
        getSharedPreferences("playos", MODE_PRIVATE).edit().putString("paired_token", token).apply()
        return JSONObject().put("ok", true).put("token", token)
    }

    private fun action(body: JSONObject, auth: String?): JSONObject {
        if (!authorized(auth)) return JSONObject().put("ok", false).put("error", "Aparelho não pareado")
        val service = PlayOsAccessibilityService.active
            ?: return JSONObject().put("ok", false).put("error", "Ative a Acessibilidade do VaYron PlayOS no A51")
        val name = body.optString("action")
        val ok = when (name) {
            "HOME" -> service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            "BACK" -> service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            "RECENTS" -> service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
            "NOTIFICATIONS" -> service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "QUICK_SETTINGS" -> service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            "TAP" -> service.tap(body.optDouble("x", .5).toFloat(), body.optDouble("y", .5).toFloat())
            "SWIPE" -> service.swipe(body.optDouble("x", .5).toFloat(), body.optDouble("y", .5).toFloat(),
                body.optDouble("x2", .5).toFloat(), body.optDouble("y2", .5).toFloat())
            else -> false
        }
        return JSONObject().put("ok", ok).put("action", name)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onDestroy() {
        running = false
        try { server?.close() } catch (_: Exception) { }
        workers.shutdownNow()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}