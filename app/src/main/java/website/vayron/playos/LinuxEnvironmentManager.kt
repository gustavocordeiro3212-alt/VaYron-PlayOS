package website.vayron.playos

import android.content.Context
import android.os.StatFs
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debian ARM64 userland managed entirely by PlayOS.
 * No root, Termux, or shell app is required on the Android host.
 */
class LinuxEnvironmentManager(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "linux/debian")
    private val work = File(app.filesDir, "linux/download")
    private val executor = Executors.newCachedThreadPool()
    private val installing = AtomicBoolean(false)
    @Volatile private var state = "not_installed"
    @Volatile private var detail = "Debian ainda não instalado"
    @Volatile private var downloaded = 0L
    @Volatile private var total = 0L
    @Volatile private var shell: Process? = null
    private val output = StringBuilder()
    private val outputLock = Any()
    @Volatile private var desktopInstallBusy = false
    @Volatile private var desktopDetail = "Desktop gráfico ainda não instalado"
    @Volatile private var desktopProxy: Process? = null
    @Volatile private var desktopPassword: String? = null
    @Volatile private var setupRunning = false

    fun status(): String {
        val installed = File(root, "bin/bash").exists() || File(root, "usr/bin/bash").exists()
        if (installed && state == "not_installed") state = "installed"
        return JSONObject()
            .put("state", if (installed && state == "not_installed") "installed" else state)
            .put("detail", detail)
            .put("downloaded", downloaded)
            .put("total", total)
            .put("installed", installed)
            .put("running", shell?.isAlive == true)
            .toString()
    }

    fun install(): String {
        if (File(root, "bin/bash").exists() || File(root, "usr/bin/bash").exists()) {
            state = "installed"
            detail = "Debian ARM64 já está instalado"
            return status()
        }
        if (!installing.compareAndSet(false, true)) return status()
        state = "preparing"
        detail = "Verificando espaço disponível"
        executor.execute {
            try {
                work.mkdirs()
                val available = StatFs(app.filesDir.absolutePath).availableBytes
                if (available < 1_200_000_000L) {
                    throw IllegalStateException("É necessário ter pelo menos 1,2 GB livres para instalar o Debian base.")
                }
                val indexUrl = "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/"
                state = "discovering"
                detail = "Localizando a imagem Debian ARM64"
                val index = readText(indexUrl)
                // Directory listings can vary in HTML formatting; extract build IDs anywhere in the listing.
                val builds = Regex("(\\d{8}_\\d{2}:\\d{2})")
                    .findAll(index).map { it.groupValues[1] }.distinct().toList().sorted()
                val build = builds.lastOrNull() ?: throw IllegalStateException("Não encontrei uma versão Debian ARM64 no servidor.")
                val base = indexUrl + build + "/"
                state = "downloading_checksum"
                detail = "Obtendo checksum da imagem " + build
                val sums = readText(base + "SHA256SUMS")
                val expected = Regex("^([a-fA-F0-9]{64})\\s+\\*?rootfs\\.tar\\.xz$", RegexOption.MULTILINE)
                    .find(sums)?.groupValues?.get(1)?.lowercase()
                    ?: throw IllegalStateException("O servidor não forneceu checksum para rootfs.tar.xz.")
                val archive = File(work, "debian-rootfs.tar.xz")
                state = "downloading"
                detail = "Baixando Debian ARM64 (aprox. 90 MB)"
                download(base + "rootfs.tar.xz", archive)
                state = "verifying"
                detail = "Conferindo SHA-256 do arquivo"
                val actual = sha256(archive)
                if (actual != expected) throw IllegalStateException("Checksum inválido. O arquivo baixado foi descartado.")
                state = "extracting"
                detail = "Extraindo o sistema Debian"
                val staging = File(app.filesDir, "linux/debian.new")
                deleteTree(staging)
                staging.mkdirs()
                extractRootfs(archive, staging)
                val marker = File(staging, "etc/os-release")
                if (!marker.exists()) throw IllegalStateException("A imagem não contém /etc/os-release.")
                deleteTree(root)
                root.parentFile?.mkdirs()
                if (!staging.renameTo(root)) throw IllegalStateException("Não consegui finalizar a instalação do Debian.")
                archive.delete()
                state = "installed"
                detail = "Debian Trixie ARM64 instalado"
            } catch (e: Exception) {
                state = "error"
                detail = e.message ?: "Falha ao instalar Debian"
            } finally {
                installing.set(false)
            }
        }
        return status()
    }

    fun startShell(): String {
        if (!File(root, "bin/bash").exists() && !File(root, "usr/bin/bash").exists()) {
            return JSONObject().put("ok", false).put("error", "Instale o Debian antes de abrir o terminal.").toString()
        }
        if (shell?.isAlive == true) return JSONObject().put("ok", true).put("message", "Terminal já está ativo").toString()
        return try {
            val nativeDir = app.applicationInfo.nativeLibraryDir
            val proot = File(nativeDir, "libproot.so")
            val loader = File(nativeDir, "libproot-loader.so")
            if (!proot.canExecute()) throw IllegalStateException("Runtime PRoot não encontrado no APK.")
            val command = mutableListOf(
                proot.absolutePath, "-0", "-r", root.absolutePath,
                "-b", "/dev", "-b", "/proc", "-b", "/sys", "-w", "/root",
                "/usr/bin/env", "-i", "HOME=/root", "USER=root", "TERM=xterm-256color",
                "LANG=C.UTF-8", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "/bin/bash", "--noprofile", "--norc", "-i"
            )
            val builder = ProcessBuilder(command).redirectErrorStream(true)
            builder.environment()["PROOT_LOADER"] = loader.absolutePath
            builder.environment()["PROOT_TMP_DIR"] = File(app.cacheDir, "proot-tmp").apply { mkdirs() }.absolutePath
            builder.environment()["TMPDIR"] = File(app.cacheDir, "proot-tmp").absolutePath
            builder.environment()["LD_LIBRARY_PATH"] = nativeDir
            synchronized(outputLock) { output.setLength(0) }
            val process = builder.start()
            shell = process
            executor.execute {
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            synchronized(outputLock) {
                                output.append(line).append('\n')
                                if (output.length > 24000) output.delete(0, output.length - 18000)
                            }
                        }
                    }
                } catch (_: Exception) { }
            }
            JSONObject().put("ok", true).put("message", "Terminal Debian iniciado").toString()
        } catch (e: Exception) {
            shell = null
            JSONObject().put("ok", false).put("error", e.message ?: "Não foi possível iniciar o PRoot").toString()
        }
    }

    fun command(value: String): String {
        val process = shell
        if (process?.isAlive != true) return JSONObject().put("ok", false).put("error", "O terminal Debian não está aberto.").toString()
        if (value.length > 2000 || value.contains('\u0000')) return JSONObject().put("ok", false).put("error", "Comando inválido.").toString()
        return try {
            process.outputStream.write((value + "\n").toByteArray(Charsets.UTF_8))
            process.outputStream.flush()
            JSONObject().put("ok", true).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Falha ao enviar comando").toString()
        }
    }

    fun readOutput(): String = synchronized(outputLock) { output.toString() }

    fun stopShell(): String {
        try { shell?.destroy() } catch (_: Exception) { }
        shell = null
        return JSONObject().put("ok", true).toString()
    }

    fun desktopStatus(): String {
        val installed = File(root, "usr/bin/startxfce4").exists() &&
            File(root, "usr/bin/vncserver").exists() && File(root, "usr/bin/websockify").exists()
        return JSONObject().put("installed", installed).put("installing", desktopInstallBusy || setupRunning)
            .put("running", desktopProxy?.isAlive == true).put("detail", if (setupRunning) detail else desktopDetail)
            .put("password", desktopPassword ?: "").toString()
    }

    /** One-tap setup: download Debian, install the graphical desktop and start remote access. */
    fun setupLinuxDesktop(): String {
        if (setupRunning) return desktopStatus()
        if (desktopProxy?.isAlive == true) return desktopStatus()
        setupRunning = true
        detail = "Preparando Linux automaticamente"
        executor.execute {
            try {
                install()
                while (installing.get()) Thread.sleep(500)
                if (state != "installed") throw IllegalStateException(detail)
                detail = "Instalando desktop gráfico e conexão remota"
                installDesktop()
                while (desktopInstallBusy) Thread.sleep(1000)
                if (!JSONObject(desktopStatus()).optBoolean("installed")) {
                    throw IllegalStateException(desktopDetail)
                }
                detail = "Iniciando área de trabalho Linux"
                val started = JSONObject(startDesktop())
                if (!started.optBoolean("ok")) throw IllegalStateException(started.optString("error", "Falha ao iniciar desktop"))
                detail = "Linux pronto para conectar"
            } catch (e: Exception) {
                detail = e.message ?: "Falha na preparação automática do Linux"
                desktopDetail = detail
            } finally {
                setupRunning = false
            }
        }
        return JSONObject().put("ok", true).put("message", "Preparação automática iniciada").toString()
    }

    fun installDesktop(): String {
        if (desktopInstallBusy) return desktopStatus()
        val current = desktopStatus()
        if (JSONObject(current).optBoolean("installed")) {
            desktopDetail = "XFCE, VNC e noVNC já estão instalados"
            return desktopStatus()
        }
        desktopInstallBusy = true
        desktopDetail = "Verificando espaço para o desktop XFCE"
        executor.execute {
            try {
                val available = StatFs(app.filesDir.absolutePath).availableBytes
                if (available < 2_000_000_000L) {
                    throw IllegalStateException("O desktop precisa de pelo menos 2 GB livres além do Debian.")
                }
                desktopDetail = "Atualizando pacotes do Debian"
                val command = "export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y --no-install-recommends xfce4 xfce4-terminal tigervnc-standalone-server novnc websockify dbus-x11 xfonts-base adwaita-icon-theme fonts-dejavu-core"
                val process = rootProcess("/bin/sh", "-lc", command)
                process.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        desktopDetail = line.take(180)
                    }
                }
                val code = process.waitFor()
                if (code != 0) throw IllegalStateException("APT terminou com código $code. Confira a conexão e o espaço livre.")
                if (!File(root, "usr/bin/startxfce4").exists() || !File(root, "usr/bin/websockify").exists()) {
                    throw IllegalStateException("A instalação terminou, mas faltam componentes do desktop.")
                }
                desktopDetail = "XFCE, VNC e noVNC instalados"
            } catch (e: Exception) {
                desktopDetail = e.message ?: "Falha ao instalar o desktop"
            } finally {
                desktopInstallBusy = false
            }
        }
        return desktopStatus()
    }

    fun startDesktop(): String {
        val status = JSONObject(desktopStatus())
        if (!status.optBoolean("installed")) {
            return JSONObject().put("ok", false).put("error", "Instale o desktop XFCE primeiro.").toString()
        }
        if (desktopProxy?.isAlive == true) {
            return JSONObject().put("ok", true).put("password", desktopPassword ?: "").toString()
        }
        return try {
            val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val random = SecureRandom()
            val password = (1..8).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
            val script = "mkdir -p /root/.vnc; printf '%s\\n%s\\n' '$password' '$password' | vncpasswd; chmod 600 /root/.vnc/passwd; printf '%s\\n' '#!/bin/sh' 'unset SESSION_MANAGER' 'unset DBUS_SESSION_BUS_ADDRESS' 'exec dbus-launch --exit-with-session startxfce4' > /root/.vnc/xstartup; chmod 700 /root/.vnc/xstartup; vncserver :1 -localhost no -geometry 1280x720 -depth 16; exec websockify --web=/usr/share/novnc 0.0.0.0:6080 127.0.0.1:5901"
            val process = rootProcess("/bin/sh", "-lc", script)
            desktopProxy = process
            desktopPassword = password
            desktopDetail = "Desktop iniciado · VNC protegido por senha"
            executor.execute {
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            desktopDetail = line.take(180)
                        }
                    }
                } catch (_: Exception) { }
            }
            JSONObject().put("ok", true).put("password", password).put("message", "Desktop iniciado").toString()
        } catch (e: Exception) {
            desktopProxy = null
            JSONObject().put("ok", false).put("error", e.message ?: "Não foi possível iniciar XFCE").toString()
        }
    }

    fun stopDesktop(): String {
        try { desktopProxy?.destroy() } catch (_: Exception) { }
        desktopProxy = null
        desktopPassword = null
        try {
            val process = rootProcess("/bin/sh", "-lc", "vncserver -kill :1 >/dev/null 2>&1 || true")
            process.waitFor()
        } catch (_: Exception) { }
        desktopDetail = "Desktop encerrado"
        return JSONObject().put("ok", true).toString()
    }

    private fun rootProcess(vararg command: String): Process {
        val nativeDir = app.applicationInfo.nativeLibraryDir
        val proot = File(nativeDir, "libproot.so")
        val loader = File(nativeDir, "libproot-loader.so")
        if (!proot.canExecute()) throw IllegalStateException("Runtime PRoot não encontrado no APK.")
        val args = mutableListOf(proot.absolutePath, "-0", "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-w", "/root")
        args.addAll(command)
        val builder = ProcessBuilder(args).redirectErrorStream(true)
        builder.environment()["PROOT_LOADER"] = loader.absolutePath
        builder.environment()["PROOT_TMP_DIR"] = File(app.cacheDir, "proot-tmp").apply { mkdirs() }.absolutePath
        builder.environment()["TMPDIR"] = File(app.cacheDir, "proot-tmp").absolutePath
        builder.environment()["LD_LIBRARY_PATH"] = nativeDir
        return builder.start()
    }

    private fun readText(address: String): String {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "VaYron-PlayOS/0.4")
        return try {
            if (c.responseCode !in 200..299) throw IllegalStateException("Servidor Debian respondeu HTTP " + c.responseCode)
            c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun download(address: String, target: File) {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "VaYron-PlayOS/0.4")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("Falha no download: HTTP " + c.responseCode)
            if (c.contentLengthLong > 300_000_000L) throw IllegalStateException("A imagem excede o limite de download de 300 MB.")
            total = c.contentLengthLong.coerceAtLeast(0)
            downloaded = 0
            c.inputStream.use { input ->
                target.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > 300_000_000L) throw IllegalStateException("Download excedeu 300 MB; arquivo interrompido.")
                        out.write(buffer, 0, count)
                    }
                }
            }
        } finally { c.disconnect() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extractRootfs(archive: File, destination: File) {
        XZInputStream(archive.inputStream().buffered()).use { xz ->
            TarArchiveInputStream(xz).use { tar ->
                var extractedBytes = 0L
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val name = entry.name.removePrefix("./")
                    if (name.isBlank()) continue
                    val out = File(destination, name)
                    if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                        throw IllegalStateException("A imagem contém um caminho de arquivo inválido.")
                    }
                    var parent = out.parentFile
                    while (parent != null && parent != destination.parentFile && parent != destination) {
                        if (parent.exists() && parent.isSymbolicLink()) throw IllegalStateException("Caminho inseguro na imagem Debian.")
                        parent = parent.parentFile
                    }
                    when {
                        entry.isDirectory -> out.mkdirs()
                        entry.isSymbolicLink -> {
                            out.parentFile?.mkdirs()
                            if (out.exists() || out.isSymbolicLink()) out.delete()
                            android.system.Os.symlink(entry.linkName, out.absolutePath)
                        }
                        entry.isLink -> {
                            val targetName = entry.linkName
                            if (targetName.startsWith("/") || targetName.split('/').any { it == ".." }) {
                                throw IllegalStateException("Hard link inválido na imagem Debian.")
                            }
                            val target = File(destination, targetName)
                            if (!target.exists() || target.isSymbolicLink()) throw IllegalStateException("Hard link aponta para um arquivo ausente.")
                            out.parentFile?.mkdirs()
                            android.system.Os.link(target.absolutePath, out.absolutePath)
                        }
                        entry.isFile -> {
                            extractedBytes += entry.size.coerceAtLeast(0)
                            if (extractedBytes > 1_500_000_000L) throw IllegalStateException("O rootfs excedeu o limite de extração de 1,5 GB.")
                            out.parentFile?.mkdirs()
                            out.outputStream().buffered().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var remaining = entry.size
                                while (remaining > 0) {
                                    val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                    if (count < 0) throw IllegalStateException("Arquivo truncado dentro da imagem Debian.")
                                    output.write(buffer, 0, count)
                                    remaining -= count
                                }
                            }
                            out.setExecutable((entry.mode and 0b001001001) != 0, false)
                            out.setReadable((entry.mode and 0b100100100) != 0, false)
                            out.setWritable((entry.mode and 0b010010010) != 0, false)
                        }
                    }
                }
            }
        }
    }

    private fun File.isSymbolicLink(): Boolean = try {
        android.system.Os.lstat(absolutePath).st_mode and android.system.OsConstants.S_IFMT == android.system.OsConstants.S_IFLNK
    } catch (_: Exception) { false }

    private fun deleteTree(file: File) {
        if (!file.exists() && !file.isSymbolicLink()) return
        if (file.isDirectory && !file.isSymbolicLink()) file.listFiles()?.forEach { deleteTree(it) }
        file.delete()
    }
}
