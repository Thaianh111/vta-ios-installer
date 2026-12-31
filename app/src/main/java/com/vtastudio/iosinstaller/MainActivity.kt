package com.vtastudio.iosinstaller

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import com.vtastudio.iosinstaller.core.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {

    // ---- màu & kích thước ----
    private val cBg = Color.parseColor("#0E1726")
    private val cCard = Color.parseColor("#1B2638")
    private val cAccent = Color.parseColor("#4FC3F7")
    private val cText = Color.WHITE
    private val cSub = Color.parseColor("#9FB0C8")
    private val cOk = Color.parseColor("#66BB6A")
    private val cErr = Color.parseColor("#EF5350")
    private val cWarn = Color.parseColor("#FFB74D")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private lateinit var store: Store
    private lateinit var content: FrameLayout
    private val tabButtons = mutableListOf<TextView>()
    private var currentTab = 0

    // ---- trạng thái màn Cài ----
    private var ipaFile: File? = null
    private var ipaInfo: IpaInfo? = null
    private var ipaDisplayName: String? = null
    private var installing = false
    private val logText = StringBuilder()

    companion object {
        private const val REQ_PICK = 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        window.statusBarColor = cBg
        window.navigationBarColor = cBg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }
        // Thanh tiêu đề
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_husky)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(10) }
            })
            addView(TextView(context).apply {
                text = "VTA iOS Installer"
                setTextColor(cText); textSize = 20f; setTypeface(typeface, Typeface.BOLD)
            })
        })
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        // Thanh tab dưới cùng
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(cCard)
        }
        listOf("📱\nThiết bị", "⬇️\nCài IPA", "🕘\nLịch sử", "🐺\nGiới thiệu").forEachIndexed { i, t ->
            val b = TextView(this).apply {
                text = t; gravity = Gravity.CENTER; textSize = 12f
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { showTab(i) }
            }
            tabButtons += b
            bar.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(bar)
        setContentView(root)

        if (!handleIncoming(intent)) showTab(if (store.phones().isEmpty()) 0 else 1)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    // =========================================================
    // Nhận IPA từ app khác ("Mở bằng" / "Chia sẻ")
    // =========================================================
    @Suppress("DEPRECATION")
    private fun handleIncoming(i: Intent?): Boolean {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri == null) return false
        showTab(1)
        loadIpa(uri)
        return true
    }

    private fun showTab(i: Int) {
        if (installing && i != 1) {
            toast("Đang cài, đợi xong đã nha.")
            return
        }
        currentTab = i
        tabButtons.forEachIndexed { idx, b -> b.setTextColor(if (idx == i) cAccent else cSub) }
        content.removeAllViews()
        content.addView(
            when (i) {
                0 -> devicesView()
                1 -> installView()
                2 -> historyView()
                else -> aboutView()
            }
        )
    }

    // =========================================================
    // Màn THIẾT BỊ
    // =========================================================
    private fun devicesView(): View {
        val col = column()
        col.addView(title("iPhone đã lưu"))
        val phones = store.phones()
        if (phones.isEmpty()) {
            col.addView(sub("Chưa có iPhone nào. Bấm \"Thêm iPhone\" hoặc \"Tìm iPhone trong mạng\".\n\nLần đầu dùng, đọc \"Chuẩn bị iPhone\" bên dưới trước nha."))
        }
        phones.forEach { p ->
            val c = card()
            c.addView(TextView(this).apply {
                text = (if (p.id == store.lastPhoneId) "✅ " else "") + p.name.ifBlank { p.host }
                setTextColor(cText); textSize = 17f; setTypeface(typeface, Typeface.BOLD)
            })
            c.addView(sub("${p.user}@${p.host}:${p.port}" + (p.iosVersion?.let { "  •  iOS $it" } ?: "")))
            val row = row()
            row.addView(smallBtn("Kiểm tra") { checkPhone(p) })
            row.addView(smallBtn("Dùng") { store.lastPhoneId = p.id; showTab(0) })
            row.addView(smallBtn("Sửa") { editPhone(p) })
            row.addView(smallBtn("Xoá") {
                AlertDialog.Builder(this).setTitle("Xoá ${p.name.ifBlank { p.host }}?")
                    .setPositiveButton("Xoá") { _, _ ->
                        store.savePhones(store.phones().filter { it.id != p.id }); showTab(0)
                    }.setNegativeButton("Thôi", null).show()
            })
            c.addView(row)
            col.addView(c)
        }
        col.addView(bigBtn("＋  Thêm iPhone") { editPhone(null) })
        col.addView(bigBtn("🔍  Tìm iPhone trong mạng", outline = true) { scanNetwork() })
        col.addView(bigBtn("📖  Chuẩn bị iPhone (đọc trước)", outline = true) { showGuide() })
        return scroll(col)
    }

    private fun editPhone(p: IPhone?, presetHost: String? = null) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText =
            EditText(this).apply { this.hint = hint; setText(value); inputType = type; isSingleLine = true }.also { box.addView(it) }
        val name = field("Tên gợi nhớ (vd: iPhone 11)", p?.name ?: "")
        val host = field("IP của iPhone (vd: 192.168.1.23)", p?.host ?: presetHost ?: "")
        val port = field("Cổng SSH", (p?.port ?: 22).toString(), InputType.TYPE_CLASS_NUMBER)
        val user = field("Tài khoản: root (rootful) hoặc mobile (rootless)", p?.user ?: "root")
        val pass = field("Mật khẩu SSH", p?.password ?: "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        box.addView(CheckBox(this).apply {
            text = "Hiện mật khẩu"
            setOnCheckedChangeListener { _, on ->
                pass.inputType = InputType.TYPE_CLASS_TEXT or
                    (if (on) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD)
                pass.setSelection(pass.text.length)
            }
        })
        AlertDialog.Builder(this)
            .setTitle(if (p == null) "Thêm iPhone" else "Sửa iPhone")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val h = host.text.toString().trim()
                if (h.isEmpty()) { toast("Chưa nhập IP"); return@setPositiveButton }
                val list = store.phones()
                val np = IPhone(
                    id = p?.id ?: UUID.randomUUID().toString(),
                    name = name.text.toString().trim(),
                    host = h,
                    port = port.text.toString().toIntOrNull() ?: 22,
                    user = user.text.toString().trim().ifBlank { "root" },
                    password = pass.text.toString(),
                    iosVersion = p?.iosVersion,
                )
                val idx = list.indexOfFirst { it.id == np.id }
                if (idx >= 0) list[idx] = np else list += np
                store.savePhones(list)
                if (store.lastPhoneId == null || list.size == 1) store.lastPhoneId = np.id
                showTab(0)
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun checkPhone(p: IPhone) {
        val dlg = progressDialog("Đang kiểm tra ${p.host}…")
        Thread {
            val msg = try {
                SshClient(p).use { ssh ->
                    ssh.connect()
                    val r = Installer(p).probe(ssh)
                    val list = store.phones()
                    list.find { it.id == p.id }?.iosVersion = r.iosVersion
                    store.savePhones(list)
                    buildString {
                        append("✅ Kết nối được\n\n")
                        append("iOS: ${r.iosVersion ?: "không đọc được"}\n")
                        append("Jailbreak: ${r.jailbreakKind}\n")
                        append("Quyền root: ${if (r.isRoot) "có (root)" else if (r.sudoWorks) "có (qua sudo)" else "KHÔNG"}\n")
                        append("Công cụ cài: ")
                        append(
                            when {
                                r.appinst != null -> "appinst ✅"
                                r.trollHelper != null -> "TrollStore ✅"
                                else -> "chưa có ❌\n\n→ Mở Sileo/Zebra cài AppSync Unified + appinst (xem \"Chuẩn bị iPhone\")."
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                "❌ " + (e.message ?: e.toString())
            }
            runOnUiThread {
                dlg.dismiss()
                AlertDialog.Builder(this).setTitle(p.name.ifBlank { p.host }).setMessage(msg)
                    .setPositiveButton("OK") { _, _ -> if (currentTab == 0) showTab(0) }.show()
            }
        }.start()
    }

    private fun scanNetwork() {
        val box = column()
        val status = sub("Đang quét…")
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 254 }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(status); box.addView(bar); box.addView(list)
        val dlg = AlertDialog.Builder(this).setTitle("Tìm iPhone (cổng 22)").setView(box)
            .setNegativeButton("Đóng", null).show()
        Thread {
            try {
                Scanner.scan(22,
                    onFound = { ip ->
                        runOnUiThread {
                            list.addView(bigBtn("📱 $ip", outline = true) {
                                dlg.dismiss(); editPhone(null, presetHost = ip)
                            })
                        }
                    },
                    onProgress = { d, t -> runOnUiThread { bar.progress = d; status.text = "Đang quét… $d/$t" } })
                runOnUiThread {
                    status.text = if (list.childCount == 0)
                        "Không thấy máy nào mở cổng 22.\nKiểm tra iPhone đã cài OpenSSH và chung Wi‑Fi chưa."
                    else "Xong. Bấm vào IP để thêm iPhone."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "❌ " + (e.message ?: e.toString()) }
            }
        }.start()
    }

    private fun showGuide() {
        AlertDialog.Builder(this).setTitle("Chuẩn bị iPhone (làm 1 lần)").setMessage(GUIDE)
            .setPositiveButton("Hiểu rồi", null).show()
    }

    // =========================================================
    // Màn CÀI IPA
    // =========================================================
    private lateinit var stepView: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var logView: TextView
    private lateinit var installBtn: TextView

    private fun installView(): View {
        val col = column()
        col.addView(title("Cài IPA vào iPhone"))

        // --- thẻ IPA ---
        val ipaCard = card()
        val info = ipaInfo
        if (info == null) {
            ipaCard.addView(sub("Chưa chọn file IPA."))
        } else {
            val top = row()
            val iconBytes = ipaFile?.let { IpaReader.readIconBytes(it, info) }
            // Icon kiểu CgBI của Apple Android không giải mã được → bỏ qua, dùng logo husky.
            val bmp = iconBytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            top.addView(ImageView(this).apply {
                if (bmp != null) setImageBitmap(bmp) else setImageResource(R.drawable.ic_husky)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(12) }
            })
            top.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = info.name; setTextColor(cText); textSize = 17f; setTypeface(typeface, Typeface.BOLD)
                })
                addView(sub("${info.bundleId}\nPhiên bản ${info.version} • ${mb(info.sizeBytes)}" +
                    (info.minIos?.let { " • cần iOS $it+" } ?: "")))
            })
            ipaCard.addView(top)
            if (info.encrypted == true) {
                ipaCard.addView(TextView(this).apply {
                    text = "⚠️ IPA này còn mã hoá từ App Store. Có thể cài được nhưng không mở được."
                    setTextColor(cWarn); textSize = 13f; setPadding(0, dp(8), 0, 0)
                })
            }
        }
        ipaCard.addView(bigBtn(if (info == null) "📂  Chọn file IPA" else "📂  Chọn file khác", outline = info != null) { pickIpa() })
        col.addView(ipaCard)

        // --- chọn iPhone ---
        val phones = store.phones()
        val phoneCard = card()
        phoneCard.addView(sub("Cài vào:"))
        var selected: IPhone? = phones.find { it.id == store.lastPhoneId } ?: phones.firstOrNull()
        if (phones.isEmpty()) {
            phoneCard.addView(bigBtn("＋  Thêm iPhone trước", outline = true) { showTab(0) })
        } else {
            val sp = Spinner(this)
            sp.adapter = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                phones.map { (it.name.ifBlank { it.host }) + "  (${it.host})" }) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    (super.getView(position, convertView, parent) as TextView).apply { setTextColor(cText) }
            }
            sp.setSelection(phones.indexOf(selected).coerceAtLeast(0))
            sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    selected = phones[pos]; store.lastPhoneId = phones[pos].id
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
            phoneCard.addView(sp)
        }
        col.addView(phoneCard)

        // --- nút cài + tiến trình ---
        installBtn = bigBtn(if (installing) "Đang cài…" else "🚀  CÀI") {
            val f = ipaFile; val p = selected
            when {
                installing -> {}
                f == null -> toast("Chọn file IPA trước nha")
                p == null -> toast("Thêm iPhone trước nha")
                else -> startInstall(f, p)
            }
        }
        col.addView(installBtn)
        stepView = TextView(this).apply { setTextColor(cText); textSize = 15f; setPadding(0, dp(8), 0, dp(4)) }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; visibility = if (installing) View.VISIBLE else View.GONE
        }
        col.addView(stepView); col.addView(progressBar)

        val logCard = card()
        logView = TextView(this).apply {
            setTextColor(cSub); textSize = 11f; typeface = Typeface.MONOSPACE
            text = logText.ifEmpty { "Log sẽ hiện ở đây." }
            setTextIsSelectable(true)
        }
        logCard.addView(logView)
        logCard.addView(smallBtn("Chép log") {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("log", logText.toString()))
            toast("Đã chép log")
        })
        col.addView(logCard)
        return scroll(col)
    }

    private fun pickIpa() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"   // nhiều trình quản lý file không gắn đúng kiểu cho .ipa nên phải mở hết
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Activity API cũ, đủ dùng")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) data?.data?.let { loadIpa(it) }
    }

    private fun loadIpa(uri: Uri) {
        val dlg = progressDialog("Đang đọc IPA…")
        Thread {
            try {
                val name = queryName(uri) ?: "app.ipa"
                // Chép vào bộ nhớ riêng của app: cần File thật để đọc zip và gửi SFTP.
                val dst = File(cacheDir, "selected.ipa")
                contentResolver.openInputStream(uri)!!.use { input -> dst.outputStream().use { input.copyTo(it) } }
                val info = IpaReader.read(dst)
                runOnUiThread {
                    dlg.dismiss()
                    ipaFile = dst; ipaInfo = info; ipaDisplayName = name
                    if (currentTab == 1) showTab(1)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dlg.dismiss()
                    AlertDialog.Builder(this).setTitle("Không đọc được IPA")
                        .setMessage(e.message ?: e.toString()).setPositiveButton("OK", null).show()
                }
            }
        }.start()
    }

    private fun queryName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun startInstall(file: File, phone: IPhone) {
        val info = ipaInfo ?: return
        installing = true
        logText.clear()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showTab(1)
        progressBar.visibility = View.VISIBLE
        val startAt = System.currentTimeMillis()
        val listener = object : InstallListener {
            override fun step(text: String) = runOnUiThread { stepView.text = text; stepView.setTextColor(cText) }
            override fun log(text: String) = runOnUiThread { appendLog(text) }
            override fun progress(sent: Long, total: Long) = runOnUiThread {
                if (total > 0) progressBar.progress = (sent * 1000 / total).toInt()
                val secs = (System.currentTimeMillis() - startAt).coerceAtLeast(1) / 1000.0
                stepView.text = "Đang gửi IPA… ${sent * 100 / total.coerceAtLeast(1)}% • ${"%.1f".format(sent / 1048576.0 / secs)} MB/s"
            }
        }
        Thread {
            var ok = false
            var note: String
            try {
                val probe = Installer(phone).install(file, listener)
                ok = true
                note = "iOS ${probe.iosVersion ?: "?"} • ${probe.tool}"
                val list = store.phones()
                list.find { it.id == phone.id }?.iosVersion = probe.iosVersion
                store.savePhones(list)
            } catch (e: Exception) {
                note = e.message ?: e.toString()
                listener.log("LỖI: $note")
            }
            store.addHistory(HistoryItem(info.name + " " + info.version, phone.name.ifBlank { phone.host },
                System.currentTimeMillis(), ok, note))
            runOnUiThread {
                installing = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                showTab(1)
                stepView.text = if (ok) "Cài thành công 🎉  Ra màn hình chính iPhone để mở app." else "❌ $note"
                stepView.setTextColor(if (ok) cOk else cErr)
                progressBar.visibility = View.GONE
            }
        }.start()
    }

    private fun appendLog(t: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logText.append("[$time] ").append(t).append('\n')
        if (::logView.isInitialized) logView.text = logText
    }

    // =========================================================
    // Màn LỊCH SỬ
    // =========================================================
    private fun historyView(): View {
        val col = column()
        col.addView(title("Lịch sử cài"))
        val h = store.history()
        if (h.isEmpty()) col.addView(sub("Chưa cài lần nào."))
        val fmt = SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US)
        h.forEach { x ->
            val c = card()
            c.addView(TextView(this).apply {
                text = (if (x.ok) "✅ " else "❌ ") + x.app
                setTextColor(cText); textSize = 15f; setTypeface(typeface, Typeface.BOLD)
            })
            c.addView(sub("${x.phone} • ${fmt.format(Date(x.time))}\n${x.note}"))
            col.addView(c)
        }
        return scroll(col)
    }

    // =========================================================
    // Màn GIỚI THIỆU
    // =========================================================
    private fun aboutView(): View {
        val col = column()
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_husky)
            layoutParams = LinearLayout.LayoutParams(dp(140), dp(140)).apply { topMargin = dp(16) }
        })
        col.addView(TextView(this).apply {
            text = "VTA iOS Installer"; setTextColor(cText); textSize = 24f
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
        })
        val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        col.addView(TextView(this).apply {
            text = "Phiên bản $ver"; setTextColor(cAccent); textSize = 16f; gravity = Gravity.CENTER
        })
        col.addView(sub("\nCài file IPA từ điện thoại Android sang iPhone đã jailbreak, qua Wi‑Fi.\n\n" +
            "Bản 0.1: hỗ trợ iPhone đã jailbreak (AppSync Unified + appinst, hoặc TrollStore).\n" +
            "Sắp có: ký bằng Apple ID cho iPhone chưa jailbreak.").apply { gravity = Gravity.CENTER })
        col.addView(TextView(this).apply {
            text = "\n© Võ Thái Anh – VTA Studio"; setTextColor(cText); textSize = 14f; gravity = Gravity.CENTER
        })
        col.addView(bigBtn("📖  Chuẩn bị iPhone", outline = true) { showGuide() })
        return scroll(col)
    }

    // =========================================================
    // Tiện ích giao diện
    // =========================================================
    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24))
    }
    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    }
    private fun scroll(v: View) = ScrollView(this).apply { addView(v); isFillViewport = true }
    private fun title(t: String) = TextView(this).apply {
        text = t; setTextColor(cText); textSize = 18f; setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(10))
    }
    private fun sub(t: String) = TextView(this).apply { text = t; setTextColor(cSub); textSize = 14f }
    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply { setColor(cCard); cornerRadius = dp(14).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
    }
    private fun bigBtn(t: String, outline: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = t; gravity = Gravity.CENTER; textSize = 16f; setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (outline) cAccent else cBg)
        setPadding(dp(12), dp(13), dp(12), dp(13))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            if (outline) { setColor(Color.TRANSPARENT); setStroke(dp(2), cAccent) } else setColor(cAccent)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(2) }
        setOnClickListener { onClick() }
    }
    private fun smallBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 13f; setTextColor(cAccent)
        setPadding(dp(4), dp(10), dp(14), dp(4))
        setOnClickListener { onClick() }
    }
    private fun progressDialog(msg: String): AlertDialog {
        val box = row().apply { setPadding(dp(24), dp(20), dp(24), dp(20)) }
        box.addView(ProgressBar(this))
        box.addView(TextView(this).apply { text = msg; textSize = 15f; setPadding(dp(16), 0, 0, 0) })
        return AlertDialog.Builder(this).setView(box).setCancelable(false).show()
    }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun mb(b: Long) = "%.1f MB".format(b / 1048576.0)
}

private const val GUIDE = """Trên iPhone đã jailbreak:

1. Mở Sileo (hoặc Zebra), cài 3 gói:
   • OpenSSH
   • AppSync Unified — thêm nguồn https://cydia.akemi.ai/ nếu chưa có
   • appinst (cùng nguồn trên)
   Có TrollStore rồi thì không cần AppSync + appinst cũng được.

2. Biết mình là jailbreak kiểu gì:
   • Rootless (Dopamine, palera1n rootless): tài khoản "mobile", mật khẩu là mật khẩu anh đặt lúc jailbreak (Dopamine: trong app Dopamine → Đặt mật khẩu).
   • Rootful (unc0ver, checkra1n, palera1n rootful): tài khoản "root", mật khẩu mặc định thường là "alpine". Nên đổi ngay cho an toàn.

3. Xem IP iPhone: Cài đặt → Wi‑Fi → bấm (i) cạnh mạng đang dùng → Địa chỉ IP.

4. iPhone và điện thoại Android phải chung một mạng Wi‑Fi (hoặc iPhone bắt hotspot của Android).

Xong thì vào tab Thiết bị → Thêm iPhone → Kiểm tra."""
