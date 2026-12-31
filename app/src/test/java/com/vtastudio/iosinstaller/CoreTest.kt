package com.vtastudio.iosinstaller

import com.vtastudio.iosinstaller.core.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreTest {

    private val plist = """<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>com.vtastudio.demo</string>
<key>CFBundleDisplayName</key><string>VTA Demo</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>CFBundleExecutable</key><string>Demo</string>
<key>MinimumOSVersion</key><string>14.0</string>
</dict></plist>"""

    /** Mach-O 64-bit tối giản có LC_ENCRYPTION_INFO_64. */
    private fun macho(cryptid: Int): ByteArray {
        val b = ByteBuffer.allocate(32 + 24 + 64).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0xFEEDFACF.toInt()); b.putInt(0x0100000C); b.putInt(0); b.putInt(2)
        b.putInt(1); b.putInt(24); b.putInt(0); b.putInt(0)
        b.putInt(0x2C); b.putInt(24); b.putInt(0x4000); b.putInt(0); b.putInt(cryptid); b.putInt(0)
        return b.array()
    }

    private fun makeIpa(entries: Map<String, ByteArray>): File {
        val f = File.createTempFile("test", ".ipa")
        ZipOutputStream(f.outputStream()).use { z ->
            entries.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
        }
        return f
    }

    private fun demoIpa(cryptid: Int = 0) = makeIpa(mapOf(
        "Payload/Demo.app/Info.plist" to plist.toByteArray(),
        "Payload/Demo.app/Demo" to macho(cryptid),
        // Info.plist của framework bên trong: không được nhầm với plist chính
        "Payload/Demo.app/Frameworks/X.framework/Info.plist" to "<plist/>".toByteArray(),
    ))

    @Test fun docThongTinIpa() {
        val info = IpaReader.read(demoIpa())
        assertEquals("VTA Demo", info.name)
        assertEquals("com.vtastudio.demo", info.bundleId)
        assertEquals("1.0", info.version)
        assertEquals("14.0", info.minIos)
        assertEquals("Payload/Demo.app/", info.appFolder)
        assertEquals(false, info.encrypted)
    }

    @Test fun phatHienIpaMaHoa() {
        assertEquals(true, IpaReader.read(demoIpa(cryptid = 1)).encrypted)
        assertEquals(true, MachO.isEncrypted(ByteArrayInputStream(macho(1))))
        assertEquals(false, MachO.isEncrypted(ByteArrayInputStream(macho(0))))
        assertNull(MachO.isEncrypted(ByteArrayInputStream(ByteArray(100))))
    }

    @Test fun ipaHongBaoLoi() {
        val notZip = File.createTempFile("bad", ".ipa").apply { writeText("khong phai zip") }
        val e1 = assertThrows(IpaException::class.java) { IpaReader.read(notZip) }
        assertTrue(e1.message!!.contains("không phải IPA"))
        val noPayload = makeIpa(mapOf("readme.txt" to "hi".toByteArray()))
        val e2 = assertThrows(IpaException::class.java) { IpaReader.read(noPayload) }
        assertTrue(e2.message!!.contains("Payload"))
    }

    @Test fun phanTichKetQuaDo() {
        val out = """
            VTA_BEGIN
            UID=501
            SWVERS=
            SYSCTL=17.0
            ROOTLESS=1
            APPINST=/var/jb/usr/bin/appinst
            VTA_PLIST_BEGIN
            <key>ProductVersion</key>
            	<string>16.5.1</string>
            VTA_PLIST_END
        """.trimIndent()
        val r = Shell.parseProbe(out, sudoWorks = true)
        assertEquals("16.5.1", r.iosVersion)      // ưu tiên plist
        assertTrue(r.rootless)
        assertFalse(r.isRoot)
        assertEquals("/var/jb/usr/bin/appinst", r.appinst)
        assertEquals("appinst", r.tool)
        val r2 = Shell.parseProbe("UID=0\nSYSCTL=15.4\nROOTLESS=0\nTROLL=/var/containers/Bundle/Application/AB/TrollStore.app/trollstorehelper", false)
        assertEquals("15.4", r2.iosVersion)
        assertEquals("TrollStore", r2.tool)
        assertTrue(Shell.installScript(r2, "/x.ipa").endsWith("install '/x.ipa'"))
    }

    @Test fun khongCoCongCuThiBaoHuongDan() {
        val r = Shell.parseProbe("UID=0\nROOTLESS=0", true)
        val e = assertThrows(FriendlyException::class.java) { Shell.installScript(r, "/x.ipa") }
        assertTrue(e.message!!.contains("AppSync"))
    }

    @Test fun lenhSudoAnToan() {
        assertEquals("'it'\\''s'", Shell.q("it's"))
        val c = Shell.privileged("rm -f '/a b'", asRoot = false)
        assertTrue(c.contains("sudo -S -p '' sh -c "))
        assertFalse("mật khẩu không được nằm trong lệnh", c.contains("alpine"))
    }

    // ---------- Test với iPhone giả (chạy trên GitHub Actions) ----------

    private fun fakeEnabled() = System.getenv("VTA_FAKE_SSH") == "1"
    private fun fake(pass: String = "alpine", port: Int = 2222) =
        IPhone(id = "t", name = "iPhone giả", host = "127.0.0.1", port = port, user = "root", password = pass)

    private val logs = mutableListOf<String>()
    private val listener = object : InstallListener {
        override fun step(text: String) { logs += "STEP $text"; println("STEP $text") }
        override fun log(text: String) { logs += text; println("LOG  $text") }
        override fun progress(sent: Long, total: Long) {}
    }

    @Test fun iphoneGia_kiemTraKetNoi() {
        Assume.assumeTrue(fakeEnabled())
        SshClient(fake()).use { ssh ->
            ssh.connect()
            val r = Installer(fake()).probe(ssh)
            assertEquals("16.6", r.iosVersion)
            assertTrue(r.isRoot)
            assertEquals("appinst", r.tool)
        }
    }

    @Test fun iphoneGia_caiThanhCong() {
        Assume.assumeTrue(fakeEnabled())
        val probe = Installer(fake()).install(demoIpa(), listener)
        assertEquals("16.6", probe.iosVersion)
        assertTrue(logs.any { it.contains("Successfully installed") })
    }

    @Test fun iphoneGia_saiMatKhau() {
        Assume.assumeTrue(fakeEnabled())
        val e = assertThrows(FriendlyException::class.java) { Installer(fake(pass = "sai")).install(demoIpa(), listener) }
        assertTrue(e.message!!, e.message!!.contains("mật khẩu"))
    }

    @Test fun iphoneGia_saiCong() {
        Assume.assumeTrue(fakeEnabled())
        val e = assertThrows(FriendlyException::class.java) { Installer(fake(port = 2299)).install(demoIpa(), listener) }
        assertTrue(e.message!!, e.message!!.contains("từ chối kết nối") || e.message!!.contains("Không"))
    }

    @Test fun iphoneGia_ipaHongBiTuChoi() {
        Assume.assumeTrue(fakeEnabled())
        val bad = makeIpa(mapOf("Payload/readme.txt" to "x".toByteArray()))
        val e = assertThrows(FriendlyException::class.java) { Installer(fake()).install(bad, listener) }
        assertTrue(e.message!!, e.message!!.contains("không thành công"))
    }
}
