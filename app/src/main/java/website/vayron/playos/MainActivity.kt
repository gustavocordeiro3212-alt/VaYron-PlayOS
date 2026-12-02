package website.vayron.playos

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private val captureRequestCode = 7312
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(PlayOsBridge(this@MainActivity), "PlayOS")
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(webView)
        immersive()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequestCode) {
            if (resultCode == RESULT_OK && data != null) {
                val intent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
                webView.post { webView.evaluateJavascript("captureStarted()", null) }
            } else webView.post { webView.evaluateJavascript("captureDenied()", null) }
        }
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() { if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed() }
    override fun onDestroy() { if (::webView.isInitialized) { webView.stopLoading(); webView.destroy() }; super.onDestroy() }
}

class PlayOsBridge(private val activity: Activity) {
    private val linux = LinuxEnvironmentManager(activity)
    @JavascriptInterface
    fun deviceInfo(): String {
        val prefs = activity.getSharedPreferences("playos", Context.MODE_PRIVATE)
        return JSONObject().put("ip", wifiIp()).put("port", RemoteControlService.PORT)
            .put("pin", prefs.getString("host_pin", "—"))
            .put("accessibility", PlayOsAccessibilityService.active != null)
            .put("capturing", ScreenCaptureService.capturing).toString()
    }

    @JavascriptInterface
    fun startHost(): String {
        val intent = Intent(activity, RemoteControlService::class.java)
        if (Build.VERSION.SDK_INT >= 26) activity.startForegroundService(intent) else activity.startService(intent)
        return JSONObject().put("ok", true).put("ip", wifiIp()).put("port", RemoteControlService.PORT).toString()
    }

    @JavascriptInterface
    fun stopHost(): String {
        activity.stopService(Intent(activity, RemoteControlService::class.java))
        return JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun requestScreenCapture(): String {
        activity.runOnUiThread { (activity as? MainActivity)?.requestScreenCapture() }
        return JSONObject().put("ok", true).put("message", "Aguardando autorização do Android").toString()
    }

    @JavascriptInterface
    fun stopScreenCapture(): String {
        val intent = Intent(activity, ScreenCaptureService::class.java).apply { action = ScreenCaptureService.ACTION_STOP }
        if (Build.VERSION.SDK_INT >= 26) activity.startForegroundService(intent) else activity.startService(intent)
        return JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun screenCaptureStatus(): String {
        return JSONObject().put("capturing", ScreenCaptureService.capturing)
            .put("width", ScreenCaptureService.frameWidth).put("height", ScreenCaptureService.frameHeight).toString()
    }

    @JavascriptInterface
    fun fetchRemoteFrameBase64(): String {
        return try {
            val prefs = activity.getSharedPreferences("playos_remote", Context.MODE_PRIVATE)
            val host = prefs.getString("ip", null) ?: return ""
            val token = prefs.getString("token", null) ?: return ""
            val connection = URL("http://" + host + ":" + RemoteControlService.PORT + "/frame").openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 1200
            connection.readTimeout = 1800
            connection.setRequestProperty("Authorization", "Bearer " + token)
            if (connection.responseCode != 200) { connection.disconnect(); return "" }
            val bytes = connection.inputStream.use { it.readBytes() }
            connection.disconnect()
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) { "" }
    }

    @JavascriptInterface
    fun desktopStatus(): String = linux.desktopStatus()

    @JavascriptInterface
    fun installDesktop(): String = linux.installDesktop()

    @JavascriptInterface
    fun setupLinuxDesktop(): String = linux.setupLinuxDesktop()

    @JavascriptInterface
    fun startDesktop(): String = linux.startDesktop()

    @JavascriptInterface
    fun stopDesktop(): String = linux.stopDesktop()

    @JavascriptInterface
    fun openDesktop(): Boolean {
        return try {
            val prefs = activity.getSharedPreferences("playos_remote", Context.MODE_PRIVATE)
            val host = prefs.getString("ip", null) ?: wifiIp()
            if (host.isBlank() || host == "Sem Wi-Fi") return false
            val address = "http://" + host + ":6080/vnc.html?host=" + host + "&port=6080&autoconnect=true&resize=scale"
            activity.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(address)))
            true
        } catch (_: Exception) { false }
    }

    @JavascriptInterface
    fun linuxStatus(): String = linux.status()

    @JavascriptInterface
    fun installLinux(): String = linux.install()

    @JavascriptInterface
    fun startLinuxShell(): String = linux.startShell()

    @JavascriptInterface
    fun sendLinuxCommand(command: String): String = linux.command(command)

    @JavascriptInterface
    fun linuxOutput(): String = linux.readOutput()

    @JavascriptInterface
    fun stopLinuxShell(): String = linux.stopShell()

    @JavascriptInterface
    fun installedApps(): String {
        val result = JSONArray()
        val pm = activity.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null && it.packageName != activity.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        for (app in apps) result.put(JSONObject().put("name", pm.getApplicationLabel(app).toString()).put("package", app.packageName))
        return result.toString()
    }

    @JavascriptInterface
    fun launchApp(packageName: String): Boolean {
        return try {
            val launch = activity.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(launch)
            true
        } catch (_: Exception) { false }
    }

    @JavascriptInterface
    fun openAccessibilitySettings() { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

    @JavascriptInterface
    fun pair(ip: String, pin: String): String {
        return try {
            val host = cleanHost(ip)
            val response = post("http://" + host + ":" + RemoteControlService.PORT + "/pair", JSONObject().put("pin", pin).toString(), null)
            val json = JSONObject(response)
            if (json.optBoolean("ok")) {
                activity.getSharedPreferences("playos_remote", Context.MODE_PRIVATE).edit()
                    .putString("ip", host).putString("token", json.getString("token")).apply()
                JSONObject().put("ok", true).put("message", "Pareado com o A51").toString()
            } else JSONObject().put("ok", false).put("message", json.optString("error", "PIN inválido")).toString()
        } catch (e: Exception) { JSONObject().put("ok", false).put("message", e.message ?: "Falha de conexão").toString() }
    }

    @JavascriptInterface
    fun remoteAction(action: String, x: Float, y: Float, x2: Float, y2: Float): String {
        return try {
            val prefs = activity.getSharedPreferences("playos_remote", Context.MODE_PRIVATE)
            val host = prefs.getString("ip", null) ?: return "{\"ok\":false,\"error\":\"Pareie com o A51 primeiro\"}"
            val token = prefs.getString("token", null) ?: return "{\"ok\":false,\"error\":\"Sem token\"}"
            val body = JSONObject().put("action", action).put("x", x).put("y", y).put("x2", x2).put("y2", y2).toString()
            post("http://" + host + ":" + RemoteControlService.PORT + "/action", body, token)
        } catch (e: Exception) { JSONObject().put("ok", false).put("error", e.message ?: "Erro").toString() }
    }

    private fun post(address: String, body: String, token: String?): String {
        val c = URL(address).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 3000; c.readTimeout = 3000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token)
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        val result = stream.bufferedReader().use { it.readText() }
        c.disconnect()
        return result
    }

    private fun cleanHost(value: String): String {
        val host = value.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        require(host.matches(Regex("[0-9.]{7,15}"))) { "Digite o IP local do A51" }
        return host
    }

    @Suppress("DEPRECATION")
    private fun wifiIp(): String {
        return try {
            val wifi = activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val n = wifi.connectionInfo.ipAddress
            if (n == 0) "Sem Wi-Fi" else listOf(n and 255, n shr 8 and 255, n shr 16 and 255, n shr 24 and 255).joinToString(".")
        } catch (_: Exception) { "Sem Wi-Fi" }
    }
}