package com.adshield.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.Executors

object DnsPacket {
    fun qname(q: ByteArray): String? {
        if (q.size < 17) return null
        var i = 12
        val sb = StringBuilder()
        while (i < q.size) {
            val len = q[i].toInt() and 0xFF
            if (len == 0) break
            if (len and 0xC0 != 0) return null
            i++
            if (i + len > q.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(q, i, len, Charsets.ISO_8859_1))
            i += len
        }
        return sb.toString().lowercase()
    }

    /** پاسخ جعلی برای دامنهٔ بلاک‌شده: A→0.0.0.0 ، AAAA→:: ، بقیه بدون پاسخ */
    fun blocked(q: ByteArray): ByteArray? {
        var i = 12
        while (i < q.size && q[i].toInt() != 0) i += (q[i].toInt() and 0xFF) + 1
        val qend = i + 1 + 4
        if (qend > q.size) return null
        val type = ((q[i + 1].toInt() and 0xFF) shl 8) or (q[i + 2].toInt() and 0xFF)
        val answer = type == 1 || type == 28
        val o = ByteArrayOutputStream()
        o.write(q[0].toInt()); o.write(q[1].toInt())
        o.write(0x80 or (q[2].toInt() and 0x01))
        o.write(0x80)
        o.write(0); o.write(1)
        o.write(0); o.write(if (answer) 1 else 0)
        o.write(0); o.write(0); o.write(0); o.write(0)
        o.write(q, 12, qend - 12)
        if (answer) {
            o.write(0xC0); o.write(0x0C)
            o.write(0); o.write(type)
            o.write(0); o.write(1)
            o.write(0); o.write(0); o.write(0); o.write(30)
            val len = if (type == 1) 4 else 16
            o.write(0); o.write(len)
            for (k in 0 until len) o.write(0)
        }
        return o.toByteArray()
    }
}

/** VPN محلی: فقط درخواست‌های DNS را می‌گیرد، دامنه‌های تبلیغاتی را می‌بندد و بقیه را به DNS انتخابی می‌فرستد. */
class AdVpnService : VpnService() {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        @Volatile var active = false
        private const val FAKE_DNS = "10.111.222.2"
        private const val NOTIF_ID = 77
    }

    private var tun: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    @Volatile private var running = false
    private val pool = Executors.newCachedThreadPool()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Store.wasOn = false
            stopVpn(); stopSelf(); return START_NOT_STICKY
        }
        stopVpn()
        startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        val b = Builder()
            .setSession("AdShield")
            .addAddress("10.111.222.1", 32)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
        try { b.addDisallowedApplication(packageName) } catch (_: Exception) {}
        for (p in Store.bypass()) try { b.addDisallowedApplication(p) } catch (_: Exception) {}
        tun = b.establish() ?: return
        running = true
        active = true
        Store.wasOn = true
        showNotif()
        Thread { Blocklist.ensureLoaded(this) }.start()
        worker = Thread { loop() }.also { it.start() }
    }

    private fun stopVpn() {
        running = false
        active = false
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        Stats.flush()
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID) } catch (_: Exception) {}
    }

    private fun showNotif() {
        if (!Store.notif) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java), flags)
            val stop = PendingIntent.getService(this, 11, Intent(this, AdVpnService::class.java).setAction(ACTION_STOP), flags)
            val b = if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel("shield", "AdShield", NotificationManager.IMPORTANCE_LOW))
                Notification.Builder(this, "shield")
            } else {
                @Suppress("DEPRECATION") Notification.Builder(this)
            }
            val act = Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "خاموش کردن", stop).build()
            val n = b.setContentTitle("سپر فعال است")
                .setContentText("تبلیغات و ردیاب‌ها مسدود می‌شوند")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentIntent(open)
                .addAction(act)
                .setOngoing(true)
                .build()
            nm.notify(NOTIF_ID, n)
        } catch (_: Exception) {}
    }

    private fun loop() {
        val fd = tun ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (running) {
                val n = input.read(buf)
                if (n <= 0) { Thread.sleep(20); continue }
                if ((buf[0].toInt() shr 4) != 4) continue
                val ihl = (buf[0].toInt() and 0x0F) * 4
                if (n < ihl + 8 || buf[9].toInt() != 17) continue
                val dstPort = ((buf[ihl + 2].toInt() and 0xFF) shl 8) or (buf[ihl + 3].toInt() and 0xFF)
                if (dstPort != 53) continue
                val pkt = buf.copyOf(n)
                pool.execute { handle(pkt, ihl, output) }
            }
        } catch (_: Exception) {
        }
    }

    private fun upstreamServers(): List<String> {
        val id = Store.upstream
        if (id == "custom") {
            val l = Store.customDns.split(",", " ", "\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (l.isNotEmpty()) return l
        } else if (id != "system") {
            val u = Ups.all.firstOrNull { it.id == id }
            if (u != null && u.servers.isNotEmpty()) return u.servers
        }
        val sys = systemDns()
        return if (sys.isNotEmpty()) sys else listOf("1.1.1.1", "8.8.8.8")
    }

    private fun systemDns(): List<String> {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val out = ArrayList<String>()
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                val lp = cm.getLinkProperties(n) ?: continue
                for (a in lp.dnsServers) if (a is Inet4Address && a.hostAddress != FAKE_DNS) out.add(a.hostAddress!!)
            }
            out.distinct()
        } catch (_: Exception) { emptyList() }
    }

    private fun doh(url: String, q: ByteArray): ByteArray? {
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.requestMethod = "POST"
            cn.doOutput = true
            cn.connectTimeout = 3000; cn.readTimeout = 4000
            cn.setRequestProperty("Content-Type", "application/dns-message")
            cn.setRequestProperty("Accept", "application/dns-message")
            cn.outputStream.use { it.write(q) }
            if (cn.responseCode != 200) null else cn.inputStream.use { it.readBytes() }
        } catch (_: Exception) { null }
    }

    private fun forward(q: ByteArray): ByteArray? {
        for (s in upstreamServers()) {
            try {
                if (s.startsWith("https://")) {
                    val r = doh(s, q)
                    if (r != null) return r else continue
                }
                DatagramSocket().use { sock ->
                    protect(sock)
                    sock.soTimeout = 3000
                    sock.send(DatagramPacket(q, q.size, InetAddress.getByName(s), 53))
                    val r = ByteArray(4096)
                    val p = DatagramPacket(r, r.size)
                    sock.receive(p)
                    return r.copyOf(p.length)
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun handle(pkt: ByteArray, ihl: Int, out: FileOutputStream) {
        val query = pkt.copyOfRange(ihl + 8, pkt.size)
        val name = DnsPacket.qname(query)
        var answer: ByteArray? = null
        if (name != null && Blocklist.isBlocked(name)) {
            answer = DnsPacket.blocked(query)
            if (answer != null) Stats.record(name, true)
        }
        if (answer == null) {
            answer = forward(query)
            if (name != null) Stats.record(name, false)
        }
        val a = answer ?: return
        val total = 20 + 8 + a.size
        val o = ByteArray(total)
        o[0] = 0x45; o[2] = (total shr 8).toByte(); o[3] = total.toByte()
        o[8] = 64; o[9] = 17
        System.arraycopy(pkt, 16, o, 12, 4)
        System.arraycopy(pkt, 12, o, 16, 4)
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((o[i].toInt() and 0xFF) shl 8) or (o[i + 1].toInt() and 0xFF)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val ck = sum.inv() and 0xFFFF
        o[10] = (ck shr 8).toByte(); o[11] = ck.toByte()
        o[20] = pkt[ihl + 2]; o[21] = pkt[ihl + 3]
        o[22] = pkt[ihl]; o[23] = pkt[ihl + 1]
        val ul = 8 + a.size
        o[24] = (ul shr 8).toByte(); o[25] = ul.toByte()
        System.arraycopy(a, 0, o, 28, a.size)
        synchronized(out) { try { out.write(o) } catch (_: Exception) {} }
    }

    override fun onRevoke() { Store.wasOn = false; stopVpn(); super.onRevoke() }
    override fun onDestroy() { stopVpn(); pool.shutdownNow(); super.onDestroy() }
}
