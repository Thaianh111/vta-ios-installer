package com.vtastudio.iosinstaller.core

import java.io.File

/** Kết quả dò iPhone qua SSH. */
data class ProbeResult(
    val iosVersion: String?,
    val rootless: Boolean,
    val appinst: String?,
    val trollHelper: String?,
    val isRoot: Boolean,
    val sudoWorks: Boolean,
) {
    val tool get() = when {
        appinst != null -> "appinst"
        trollHelper != null -> "TrollStore"
        else -> null
    }
    val jailbreakKind get() = if (rootless) "rootless" else "rootful"
}

object Shell {
    /** Bọc chuỗi trong dấu nháy đơn an toàn cho sh. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    // Vì sao thêm PATH: lệnh chạy qua SSH không đọc profile, nên ở máy rootless sẽ không thấy /var/jb/usr/bin.
    const val PATH_PREFIX =
        "export PATH=/var/jb/usr/local/bin:/var/jb/usr/bin:/var/jb/bin:/var/jb/usr/sbin:/var/jb/sbin:" +
            "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin:\$PATH; "

    /**
     * Tạo lệnh chạy với quyền root.
     * - Đăng nhập root: chạy thẳng.
     * - Đăng nhập mobile (thường gặp ở rootless): qua sudo -S, mật khẩu đưa vào stdin, không lộ trong lệnh.
     */
    fun privileged(script: String, asRoot: Boolean): String =
        if (asRoot) PATH_PREFIX + "sh -c " + q(script)
        else PATH_PREFIX + "sudo -S -p '' sh -c " + q(PATH_PREFIX + script)

    val PROBE_SCRIPT = """
        echo VTA_BEGIN
        echo "UID=${'$'}(id -u)"
        echo "SWVERS=${'$'}(sw_vers -productVersion 2>/dev/null)"
        echo "SYSCTL=${'$'}(sysctl -n kern.osproductversion 2>/dev/null)"
        if [ -d /var/jb ]; then echo ROOTLESS=1; else echo ROOTLESS=0; fi
        for p in "${'$'}(command -v appinst 2>/dev/null)" /var/jb/usr/bin/appinst /usr/bin/appinst /usr/local/bin/appinst; do
          if [ -n "${'$'}p" ] && [ -x "${'$'}p" ]; then echo "APPINST=${'$'}p"; break; fi
        done
        for p in /var/containers/Bundle/Application/*/TrollStore.app/trollstorehelper; do
          if [ -f "${'$'}p" ]; then echo "TROLL=${'$'}p"; break; fi
        done
        echo VTA_PLIST_BEGIN
        cat /System/Library/CoreServices/SystemVersion.plist 2>/dev/null
        echo
        echo VTA_PLIST_END
    """.trimIndent()

    fun parseProbe(out: String, sudoWorks: Boolean): ProbeResult {
        val lines = out.lines()
        fun v(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter("=")?.trim()?.takeIf { it.isNotEmpty() }
        val plist = out.substringAfter("VTA_PLIST_BEGIN", "").substringBefore("VTA_PLIST_END", "")
        val fromPlist = Regex("<key>ProductVersion</key>\\s*<string>([^<]+)</string>").find(plist)?.groupValues?.get(1)
        return ProbeResult(
            iosVersion = fromPlist ?: v("SWVERS") ?: v("SYSCTL"),
            rootless = v("ROOTLESS") == "1",
            appinst = v("APPINST"),
            trollHelper = v("TROLL"),
            isRoot = v("UID") == "0",
            sudoWorks = sudoWorks,
        )
    }

    /** Lệnh cài IPA. Ưu tiên appinst (AppSync), không có thì dùng TrollStore. */
    fun installScript(probe: ProbeResult, remoteIpa: String): String = when {
        probe.appinst != null -> "${q(probe.appinst)} ${q(remoteIpa)}"
        probe.trollHelper != null -> "${q(probe.trollHelper)} install ${q(remoteIpa)}"
        else -> throw FriendlyException(
            "iPhone chưa có công cụ cài. Mở Sileo/Zebra cài AppSync Unified + appinst (xem Hướng dẫn).")
    }
}

/** Các bước cài, báo về giao diện qua listener. */
interface InstallListener {
    fun step(text: String)
    fun log(text: String)
    fun progress(sent: Long, total: Long)
}

class Installer(private val phone: IPhone) {

    companion object {
        const val REMOTE_DIR = "/var/mobile/Documents/VTAInstaller"
    }

    /** Chạy lệnh cần quyền root, tự chọn chạy thẳng hay qua sudo. */
    private fun runPrivileged(ssh: SshClient, script: String, asRoot: Boolean, timeoutMs: Long = 120_000): ExecResult {
        val cmd = Shell.privileged(script, asRoot)
        return if (asRoot) ssh.exec(cmd, timeoutMs = timeoutMs)
        else ssh.exec(cmd, stdin = phone.password + "\n", timeoutMs = timeoutMs)
    }

    fun probe(ssh: SshClient, l: InstallListener? = null): ProbeResult {
        val first = ssh.exec(Shell.PATH_PREFIX + Shell.PROBE_SCRIPT)
        val basic = Shell.parseProbe(first.out, sudoWorks = false)
        if (basic.isRoot) return basic.copy(sudoWorks = true)
        // Không phải root: thử sudo để thấy được TrollStore (thư mục của nó chỉ root mới đọc được).
        val viaSudo = runPrivileged(ssh, Shell.PROBE_SCRIPT, asRoot = false)
        return if (viaSudo.ok && viaSudo.out.contains("VTA_BEGIN")) {
            Shell.parseProbe(viaSudo.out, sudoWorks = true)
        } else {
            l?.log("sudo không dùng được: ${viaSudo.all.take(200)}")
            basic
        }
    }

    fun install(localIpa: File, l: InstallListener): ProbeResult {
        SshClient(phone).use { ssh ->
            l.step("Đang kết nối ${phone.host}…")
            ssh.connect()
            l.log("Đã kết nối SSH với ${phone.user}@${phone.host}:${phone.port}")

            l.step("Đang kiểm tra iPhone…")
            val probe = probe(ssh, l)
            l.log("iOS ${probe.iosVersion ?: "?"} • jailbreak ${probe.jailbreakKind} • công cụ: ${probe.tool ?: "không có"}")
            val asRoot = probe.isRoot
            if (!asRoot && !probe.sudoWorks) {
                throw FriendlyException("Tài khoản ${phone.user} không có quyền sudo. Thử đăng nhập bằng root.")
            }
            if (probe.tool == null) Shell.installScript(probe, "")   // ném lỗi hướng dẫn cài công cụ, trước khi tốn công gửi file

            val remote = "$REMOTE_DIR/vta_${System.currentTimeMillis()}.ipa"
            ssh.exec("mkdir -p ${Shell.q(REMOTE_DIR)}").also {
                if (!it.ok) l.log("mkdir: ${it.all}")
            }

            l.step("Đang gửi IPA sang iPhone…")
            ssh.upload(localIpa, remote) { s, t -> l.progress(s, t) }
            l.log("Đã gửi ${localIpa.length() / 1024} KB tới $remote")

            l.step("Đang cài bằng ${probe.tool}…")
            val res = runPrivileged(ssh, Shell.installScript(probe, remote), asRoot, timeoutMs = 600_000)
            l.log("Kết quả cài (mã ${res.exit}):\n${res.all.ifBlank { "(không in gì)" }}")

            l.step("Đang dọn file tạm…")
            runPrivileged(ssh, "rm -f ${Shell.q(remote)}", asRoot)

            if (!res.ok || looksFailed(res.all)) {
                throw FriendlyException(explainFailure(res.all))
            }
            return probe
        }
    }

    // Vì sao không chỉ dựa vào mã thoát: vài bản appinst cũ báo lỗi mà vẫn trả về 0.
    private fun looksFailed(text: String): Boolean {
        val t = text.lowercase()
        return (t.contains("failed to install") || t.contains("installation failed")) && !t.contains("success")
    }

    private fun explainFailure(text: String): String {
        val t = text.lowercase()
        return when {
            t.contains("incorrect password") || t.contains("sorry, try again") -> "Mật khẩu sudo sai."
            t.contains("signature") || t.contains("verify") -> "iPhone từ chối chữ ký của app. Kiểm tra AppSync Unified đã cài và bật chưa."
            t.contains("space") -> "iPhone không đủ dung lượng."
            t.contains("minimumosversion") || t.contains("incompatible") -> "App này cần bản iOS mới hơn bản trên iPhone."
            else -> "Cài không thành công. Xem log bên dưới để biết chi tiết."
        }
    }
}
