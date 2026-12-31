package com.vtastudio.iosinstaller.core

import com.dd.plist.NSArray
import com.dd.plist.NSDictionary
import com.dd.plist.NSString
import com.dd.plist.PropertyListParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** Thông tin đọc được từ một file IPA. Không phụ thuộc Android để chạy test trên máy tính được. */
data class IpaInfo(
    val name: String,
    val bundleId: String,
    val version: String,
    val minIos: String?,
    val sizeBytes: Long,
    val appFolder: String,          // vd "Payload/Demo.app/"
    val iconEntry: String?,         // đường dẫn file icon trong IPA (có thể null)
    val encrypted: Boolean?,        // true = còn mã hoá App Store, null = không kiểm tra được
)

class IpaException(message: String) : Exception(message)

object IpaReader {

    fun read(file: File): IpaInfo {
        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            throw IpaException("File này không phải IPA (không mở được dạng zip).")
        }
        zip.use { z ->
            // Tìm Payload/<tên>.app/Info.plist (đúng cấp, không lấy Info.plist của framework bên trong)
            val plistEntry = z.entries().asSequence().firstOrNull { e ->
                val n = e.name
                n.startsWith("Payload/") && n.endsWith(".app/Info.plist") &&
                    n.count { it == '/' } == 2
            } ?: throw IpaException("IPA hỏng: không thấy Payload/*.app/Info.plist.")

            val appFolder = plistEntry.name.removeSuffix("Info.plist")
            val dict = try {
                z.getInputStream(plistEntry).use { PropertyListParser.parse(it.readBytes()) } as NSDictionary
            } catch (e: Exception) {
                throw IpaException("IPA hỏng: không đọc được Info.plist.")
            }

            fun str(key: String): String? = (dict.objectForKey(key) as? NSString)?.content?.takeIf { it.isNotBlank() }

            val bundleId = str("CFBundleIdentifier") ?: throw IpaException("IPA hỏng: thiếu bundle id.")
            val name = str("CFBundleDisplayName") ?: str("CFBundleName")
                ?: appFolder.removePrefix("Payload/").removeSuffix(".app/")
            val version = str("CFBundleShortVersionString") ?: str("CFBundleVersion") ?: "?"
            val exec = str("CFBundleExecutable")

            val encrypted = exec?.let { ex ->
                val entry = z.getEntry(appFolder + ex) ?: return@let null
                try {
                    z.getInputStream(entry).use { MachO.isEncrypted(it) }
                } catch (e: Exception) {
                    null
                }
            }

            return IpaInfo(
                name = name,
                bundleId = bundleId,
                version = version,
                minIos = str("MinimumOSVersion"),
                sizeBytes = file.length(),
                appFolder = appFolder,
                iconEntry = findIcon(z, appFolder, dict),
                encrypted = encrypted,
            )
        }
    }

    /** Đọc bytes của icon (có thể là PNG kiểu CgBI của Apple, Android có khi không giải mã được). */
    fun readIconBytes(file: File, info: IpaInfo): ByteArray? {
        val entryName = info.iconEntry ?: return null
        return try {
            ZipFile(file).use { z -> z.getEntry(entryName)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
        } catch (e: Exception) {
            null
        }
    }

    private fun findIcon(z: ZipFile, appFolder: String, dict: NSDictionary): String? {
        val names = mutableListOf<String>()
        fun collect(d: NSDictionary?) {
            val primary = (d?.objectForKey("CFBundlePrimaryIcon") as? NSDictionary) ?: return
            (primary.objectForKey("CFBundleIconFiles") as? NSArray)?.array?.forEach { o ->
                (o as? NSString)?.content?.let { names += it }
            }
        }
        collect(dict.objectForKey("CFBundleIcons") as? NSDictionary)
        collect(dict.objectForKey("CFBundleIcons~ipad") as? NSDictionary)
        (dict.objectForKey("CFBundleIconFiles") as? NSArray)?.array?.forEach { o ->
            (o as? NSString)?.content?.let { names += it }
        }
        if (names.isEmpty()) names += "AppIcon"
        // Lấy file png to nhất có tên bắt đầu bằng tên icon, nằm ngay trong thư mục .app
        val candidates = z.entries().asSequence().filter { e ->
            val rest = e.name.removePrefix(appFolder)
            e.name.startsWith(appFolder) && !rest.contains('/') && rest.endsWith(".png", true) &&
                names.any { n -> rest.startsWith(n.removeSuffix(".png")) }
        }.toList()
        return candidates.maxByOrNull { it.size }?.name
    }
}

/** Đọc đầu file Mach-O để biết app còn mã hoá FairPlay (tải từ App Store) hay không. */
object MachO {
    private const val MH_MAGIC = 0xFEEDFACE.toInt()
    private const val MH_MAGIC_64 = 0xFEEDFACF.toInt()
    private const val FAT_MAGIC = 0xCAFEBABE.toInt()
    private const val LC_ENCRYPTION_INFO = 0x21
    private const val LC_ENCRYPTION_INFO_64 = 0x2C

    /** Chỉ đọc vài chục KB đầu, không nạp cả file thực thi vào bộ nhớ. */
    fun isEncrypted(input: InputStream): Boolean? {
        val head = readUpTo(input, 64 * 1024)
        if (head.size < 32) return null
        val beMagic = beInt(head, 0)
        if (beMagic == FAT_MAGIC) {
            // File "fat" chứa nhiều kiến trúc: lấy offset của kiến trúc đầu tiên rồi đọc tiếp tới đó.
            val nArch = beInt(head, 4)
            if (nArch < 1 || nArch > 16) return null
            val offset = beInt(head, 8 + 8).toLong() and 0xFFFFFFFFL
            if (offset < head.size) {
                return parseThin(head.copyOfRange(offset.toInt(), head.size))
            }
            var toSkip = offset - head.size
            while (toSkip > 0) {
                val s = input.skip(toSkip)
                if (s <= 0) return null
                toSkip -= s
            }
            return parseThin(readUpTo(input, 64 * 1024))
        }
        return parseThin(head)
    }

    private fun parseThin(b: ByteArray): Boolean? {
        if (b.size < 32) return null
        val magic = leInt(b, 0)
        val is64 = when (magic) {
            MH_MAGIC_64 -> true
            MH_MAGIC -> false
            else -> return null
        }
        val ncmds = leInt(b, 16)
        var off = if (is64) 32 else 28
        repeat(ncmds) {
            if (off + 8 > b.size) return null
            val cmd = leInt(b, off)
            val size = leInt(b, off + 4)
            if (cmd == LC_ENCRYPTION_INFO || cmd == LC_ENCRYPTION_INFO_64) {
                if (off + 20 > b.size) return null
                return leInt(b, off + 16) != 0   // cryptid
            }
            if (size <= 0) return null
            off += size
        }
        return false   // không có lệnh mã hoá → không mã hoá
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val buf = ByteArray(max)
        var n = 0
        while (n < max) {
            val r = input.read(buf, n, max - n)
            if (r < 0) break
            n += r
        }
        return buf.copyOf(n)
    }

    private fun leInt(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun beInt(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
}
