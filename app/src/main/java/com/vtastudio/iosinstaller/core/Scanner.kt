package com.vtastudio.iosinstaller.core

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Quét mạng Wi‑Fi hiện tại tìm máy mở cổng SSH (iPhone đã cài OpenSSH). */
object Scanner {

    /** IP của máy này trong mạng LAN (ưu tiên wlan). */
    fun localIp(): String? {
        val ifs = NetworkInterface.getNetworkInterfaces()?.toList() ?: return null
        val sorted = ifs.filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
        for (ni in sorted) {
            for (a in ni.inetAddresses.toList()) {
                if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress
            }
        }
        return null
    }

    fun scan(port: Int = 22, onFound: (String) -> Unit, onProgress: (done: Int, total: Int) -> Unit): List<String> {
        val me = localIp() ?: throw FriendlyException("Điện thoại chưa kết nối Wi‑Fi.")
        val prefix = me.substringBeforeLast('.')
        val found = java.util.Collections.synchronizedList(mutableListOf<String>())
        val pool = Executors.newFixedThreadPool(48)
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        for (i in 1..254) {
            val ip = "$prefix.$i"
            if (ip == me) { onProgress(done.incrementAndGet(), 254); continue }
            pool.execute {
                try {
                    Socket().use { s ->
                        s.connect(InetSocketAddress(ip, port), 600)
                        found += ip
                        onFound(ip)
                    }
                } catch (_: Exception) {
                } finally {
                    onProgress(done.incrementAndGet(), 254)
                }
            }
        }
        pool.shutdown()
        pool.awaitTermination(30, TimeUnit.SECONDS)
        return found.sortedBy { it.substringAfterLast('.').toIntOrNull() ?: 0 }
    }
}
