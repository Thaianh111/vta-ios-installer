package com.vtastudio.iosinstaller

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.vtastudio.iosinstaller.core.IPhone
import org.json.JSONArray
import org.json.JSONObject

data class HistoryItem(val app: String, val phone: String, val time: Long, val ok: Boolean, val note: String)

/** Lưu danh sách iPhone (mật khẩu được mã hoá) và lịch sử cài. */
class Store(ctx: Context) {
    private val secure: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            "phones_secure",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            ctx,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // Vì sao có đường lùi: vài máy lỗi Keystore sau khi khôi phục backup. Thà lưu thường còn hơn app crash.
        ctx.getSharedPreferences("phones_fallback", Context.MODE_PRIVATE)
    }
    private val plain = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun phones(): MutableList<IPhone> {
        val arr = JSONArray(secure.getString("phones", "[]"))
        return MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            IPhone(
                id = o.getString("id"),
                name = o.optString("name"),
                host = o.getString("host"),
                port = o.optInt("port", 22),
                user = o.optString("user", "root"),
                password = o.optString("password"),
                iosVersion = o.optString("ios").ifBlank { null },
            )
        }
    }

    fun savePhones(list: List<IPhone>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id); put("name", p.name); put("host", p.host); put("port", p.port)
                put("user", p.user); put("password", p.password); put("ios", p.iosVersion ?: "")
            })
        }
        secure.edit().putString("phones", arr.toString()).apply()
    }

    fun history(): List<HistoryItem> {
        val arr = JSONArray(plain.getString("history", "[]"))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            HistoryItem(o.optString("app"), o.optString("phone"), o.optLong("time"), o.optBoolean("ok"), o.optString("note"))
        }
    }

    fun addHistory(h: HistoryItem) {
        val list = (listOf(h) + history()).take(100)
        val arr = JSONArray()
        list.forEach { x ->
            arr.put(JSONObject().apply {
                put("app", x.app); put("phone", x.phone); put("time", x.time); put("ok", x.ok); put("note", x.note)
            })
        }
        plain.edit().putString("history", arr.toString()).apply()
    }

    var lastPhoneId: String?
        get() = plain.getString("lastPhone", null)
        set(v) = plain.edit().putString("lastPhone", v).apply()
}
