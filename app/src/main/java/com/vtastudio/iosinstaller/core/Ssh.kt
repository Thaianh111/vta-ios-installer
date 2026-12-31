package com.vtastudio.iosinstaller.core

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class IPhone(
    val id: String,
    var name: String,
    var host: String,
    var port: Int = 22,
    var user: String = "root",
    var password: String = "",
    var iosVersion: String? = null,
)

data class ExecResult(val exit: Int, val out: String, val err: String) {
    val ok get() = exit == 0
    val all get() = (out + "\n" + err).trim()
}

/** Lỗi có sẵn câu giải thích tiếng Việt để hiện thẳng cho người dùng. */
class FriendlyException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Trả lời mọi câu hỏi mật khẩu của server bằng mật khẩu người dùng đã nhập. */
private class PasswordAnswerer(private val pw: String) : UserInfo, UIKeyboardInteractive {
    override fun getPassphrase(): String? = null
    override fun getPassword(): String = pw
    override fun promptPassword(message: String?) = true
    override fun promptPassphrase(message: String?) = false
    override fun promptYesNo(message: String?) = true
    override fun showMessage(message: String?) {}
    override fun promptKeyboardInteractive(
        destination: String?, name: String?, instruction: String?, prompt: Array<out String>?, echo: BooleanArray?,
    ): Array<String> = Array(prompt?.size ?: 0) { pw }
}

class SshClient(private val phone: IPhone) : AutoCloseable {
    private var session: Session? = null

    fun connect(timeoutMs: Int = 8000) {
        val jsch = JSch()
        val s = jsch.getSession(phone.user, phone.host, phone.port)
        s.setPassword(phone.password)
        // Vì sao tắt kiểm tra host key: mỗi lần jailbreak lại iPhone sẽ đổi khoá, bắt người dùng xác nhận chỉ gây rối.
        s.setConfig("StrictHostKeyChecking", "no")
        s.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        s.setServerAliveInterval(15000)
        // Vì sao: vài bản OpenSSH trên iPhone hỏi mật khẩu kiểu keyboard-interactive; không trả lời thì JSch báo "Auth cancel".
        s.userInfo = PasswordAnswerer(phone.password)
        try {
            s.connect(timeoutMs)
        } catch (e: JSchException) {
            throw friendly(e)
        }
        session = s
    }

    private fun friendly(e: JSchException): FriendlyException {
        val c = e.cause
        val msg = e.message ?: ""
        return when {
            msg.contains("Auth fail", true) || msg.contains("Auth cancel", true) ||
                msg.contains("Too many authentication", true) ->
                FriendlyException("Sai tên đăng nhập hoặc mật khẩu SSH.", e)
            c is UnknownHostException -> FriendlyException("Không hiểu địa chỉ IP \"${phone.host}\".", e)
            c is ConnectException -> FriendlyException(
                "iPhone từ chối kết nối ở cổng ${phone.port}. Kiểm tra iPhone đã cài OpenSSH chưa.", e)
            c is SocketTimeoutException || msg.contains("timeout", true) -> FriendlyException(
                "Không tìm thấy iPhone ở ${phone.host}. Kiểm tra IP và hai máy có chung Wi‑Fi không.", e)
            c is NoRouteToHostException -> FriendlyException(
                "Không tới được ${phone.host}. Hai máy phải chung một mạng Wi‑Fi.", e)
            else -> FriendlyException("Lỗi kết nối SSH: $msg", e)
        }
    }

    private fun requireSession() = session ?: throw IllegalStateException("Chưa kết nối")

    fun exec(command: String, stdin: String? = null, timeoutMs: Long = 120_000): ExecResult {
        val ch = requireSession().openChannel("exec") as ChannelExec
        ch.setCommand(command)
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        ch.setOutputStream(out)
        ch.setErrStream(err)
        // Vì sao lấy ở đây: luồng stdin của JSch phải mở trước connect(), mở sau sẽ không gửi được.
        val input = ch.outputStream
        ch.connect(10_000)
        if (stdin != null) {
            input.write(stdin.toByteArray())
            input.flush()
        }
        input.close()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!ch.isClosed) {
            if (System.currentTimeMillis() > deadline) {
                ch.disconnect()
                throw FriendlyException("Lệnh chạy quá lâu trên iPhone (quá ${timeoutMs / 1000} giây).")
            }
            Thread.sleep(100)
        }
        val code = ch.exitStatus
        ch.disconnect()
        return ExecResult(code, out.toString(Charsets.UTF_8.name()), err.toString(Charsets.UTF_8.name()))
    }

    fun upload(local: File, remotePath: String, onProgress: (sent: Long, total: Long) -> Unit) {
        val ch = requireSession().openChannel("sftp") as ChannelSftp
        ch.connect(10_000)
        try {
            val total = local.length()
            var sent = 0L
            FileInputStream(local).use { input ->
                ch.put(input, remotePath, object : SftpProgressMonitor {
                    override fun init(op: Int, src: String?, dest: String?, max: Long) {}
                    override fun count(count: Long): Boolean {
                        sent += count
                        onProgress(sent, total)
                        return true
                    }
                    override fun end() {}
                }, ChannelSftp.OVERWRITE)
            }
        } catch (e: Exception) {
            throw FriendlyException("Gửi file sang iPhone bị lỗi: ${e.message}. iPhone còn đủ dung lượng không?", e)
        } finally {
            ch.disconnect()
        }
    }

    override fun close() {
        session?.disconnect()
        session = null
    }
}
