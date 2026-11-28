package com.adshield.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class SpeedActivity : Base() {
    private lateinit var gauge: GaugeView
    private lateinit var tvPing: TextView
    private lateinit var tvDown: TextView
    private lateinit var tvUp: TextView
    @Volatile private var running = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("تست سرعت")
        gauge = GaugeView(this).apply { valueText = "0.0"; label = "آماده" }
        col.add(gauge, -1, 260)
        tvPing = tv("—", 20f, T.text, true)
        tvDown = tv("—", 20f, T.text, true)
        tvUp = tv("—", 20f, T.text, true)
        val row = LinearLayout(this)
        fun box(t: String, v: TextView, l: Int, r: Int) {
            val c = card()
            c.addView(tv(t, 12f, T.sub)); c.addView(v)
            row.add(c, 0, -2, l, 0, r, 0, 1f)
        }
        box("پینگ (ms)", tvPing, 0, 4); box("دانلود (Mbps)", tvDown, 4, 4); box("آپلود (Mbps)", tvUp, 4, 0)
        col.add(row, t = 8)
        col.add(goldBtn("شروع تست") { startTest() }, t = 14)
        col.add(label("تست از سرور Cloudflare انجام می‌شود و حدود ۲۰ تا ۳۰ مگابایت مصرف دارد. اگر VPN دیگری روشن باشد نتیجه همان را نشان می‌دهد.").apply { gravity = Gravity.CENTER }, t = 10)
    }

    private fun setGauge(v: Double, label: String) = ui { gauge.value = v.toFloat(); gauge.valueText = String.format(Locale.US, "%.1f", v); gauge.label = label; gauge.invalidate() }

    private fun startTest() {
        if (running) return
        running = true
        tvPing.text = "…"; tvDown.text = "…"; tvUp.text = "…"
        bg {
            try {
                setGauge(0.0, "پینگ")
                val p = ping()
                ui { tvPing.text = if (p < 0) "خطا" else p.toString() }
                setGauge(0.0, "دانلود")
                val d = transfer(false) { setGauge(it, "Mbps · دانلود") }
                ui { tvDown.text = if (d < 0) "خطا" else String.format(Locale.US, "%.1f", d) }
                setGauge(0.0, "آپلود")
                val u = transfer(true) { setGauge(it, "Mbps · آپلود") }
                ui { tvUp.text = if (u < 0) "خطا" else String.format(Locale.US, "%.1f", u) }
                setGauge(maxOf(d, 0.0), "پایان تست")
            } finally { running = false }
        }
    }

    private fun ping(): Long {
        return try {
            val ip = InetAddress.getByName("speed.cloudflare.com")
            var best = Long.MAX_VALUE
            for (i in 0 until 5) {
                val t0 = System.nanoTime()
                Socket().use { it.connect(InetSocketAddress(ip, 443), 3000) }
                best = minOf(best, (System.nanoTime() - t0) / 1_000_000)
            }
            best
        } catch (_: Exception) { -1L }
    }

    /** ۴ اتصال هم‌زمان به مدت ۸ ثانیه؛ سرعت لحظه‌ای را گزارش می‌کند */
    private fun transfer(up: Boolean, onSpeed: (Double) -> Unit): Double {
        val total = AtomicLong(0)
        val secs = 8
        val t0 = System.nanoTime()
        val end = t0 + secs * 1_000_000_000L
        val urls = if (up) listOf("https://speed.cloudflare.com/__up") else listOf("https://speed.cloudflare.com/__down?bytes=100000000", "https://proof.ovh.net/files/100Mb.dat")
        val errors = AtomicLong(0)
        val threads = (0 until 4).map {
            Thread {
                try {
                    if (up) {
                        val cn = URL(urls[0]).openConnection() as HttpURLConnection
                        cn.requestMethod = "POST"; cn.doOutput = true
                        cn.connectTimeout = 5000; cn.readTimeout = 10000
                        cn.setChunkedStreamingMode(65536)
                        val buf = ByteArray(65536)
                        val o = cn.outputStream
                        while (System.nanoTime() < end) { o.write(buf); total.addAndGet(buf.size.toLong()) }
                        try { cn.disconnect() } catch (_: Exception) {}
                    } else {
                        var done = false
                        for (u in urls) {
                            if (done) break
                            try {
                                val cn = URL(u).openConnection() as HttpURLConnection
                                cn.connectTimeout = 5000; cn.readTimeout = 8000
                                cn.setRequestProperty("User-Agent", Net.UA)
                                val i = cn.inputStream
                                val buf = ByteArray(65536)
                                while (System.nanoTime() < end) {
                                    val n = i.read(buf)
                                    if (n < 0) break
                                    total.addAndGet(n.toLong())
                                }
                                try { cn.disconnect() } catch (_: Exception) {}
                                done = true
                            } catch (_: Exception) {}
                        }
                        if (!done) errors.incrementAndGet()
                    }
                } catch (_: Exception) { errors.incrementAndGet() }
            }.also { t -> t.start() }
        }
        while (System.nanoTime() < end && threads.any { it.isAlive }) {
            Thread.sleep(250)
            val el = (System.nanoTime() - t0) / 1e9
            if (el > 0.5) onSpeed(total.get() * 8 / 1e6 / el)
        }
        for (t in threads) try { t.join(1500) } catch (_: Exception) {}
        val el = (minOf(System.nanoTime(), end) - t0) / 1e9
        if (total.get() == 0L) return -1.0
        return total.get() * 8 / 1e6 / el
    }
}

class NetInfoActivity : Base() {
    private lateinit var box: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("اطلاعات شبکه")
        box = card()
        col.add(box, t = 6)
        col.add(goldBtn("تازه‌سازی") { load() }, t = 12)
        load()
    }

    private fun kv(k: String, v: String, color: Int = T.text) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        r.add(tv(k, 13f, T.sub), 110, -2)
        r.add(tv(v, 14f, color).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START }, 0, -2, weight = 1f)
        r.setOnClickListener { copy(v) }
        box.addView(r)
    }

    private fun load() {
        box.removeAllViews()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        var vpn = false
        var type = "—"; var iface = "—"; var addrs = "—"; var dns = "—"; var pdns = "—"
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) { vpn = true; continue }
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "اینترنت موبایل"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "نامشخص"
            }
            val lp = cm.getLinkProperties(n)
            if (lp != null) {
                iface = lp.interfaceName ?: "—"
                addrs = lp.linkAddresses.joinToString("\n") { it.address.hostAddress ?: "" }.ifBlank { "—" }
                dns = lp.dnsServers.joinToString("\n") { it.hostAddress ?: "" }.ifBlank { "—" }
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    pdns = if (lp.isPrivateDnsActive) "روشن (" + (lp.privateDnsServerName ?: "خودکار") + ")" else "خاموش"
                }
            }
        }
        kv("نوع اتصال", type)
        kv("رابط", iface)
        kv("IP محلی", addrs)
        kv("DNS شبکه", dns)
        kv("DNS خصوصی", pdns)
        kv("VPN", if (vpn) "فعال" else "غیرفعال")
        kv("سپر", if (AdVpnService.active) "روشن" else "خاموش", if (AdVpnService.active) T.ok else T.sub)
        kv("IP عمومی", "در حال دریافت ...", T.sub)
        bg {
            val j = Net.get("https://ipwho.is/", 200_000, 8000)
            ui {
                val last = box.getChildAt(box.childCount - 1)
                box.removeView(last)
                if (j == null) { kv("IP عمومی", "دریافت نشد", T.bad); return@ui }
                try {
                    val o = JSONObject(j)
                    kv("IP عمومی", o.optString("ip", "—"))
                    kv("کشور", o.optString("country", "—"))
                    kv("شهر", o.optString("city", "—"))
                    val c = o.optJSONObject("connection")
                    if (c != null) {
                        kv("اپراتور", c.optString("isp", "—"))
                        kv("ASN", "AS" + c.optString("asn", "—"))
                    }
                } catch (_: Exception) { kv("IP عمومی", "پاسخ نامعتبر", T.bad) }
            }
        }
    }
}

class PingActivity : Base() {
    private lateinit var out: TextView
    private lateinit var host: android.widget.EditText
    private lateinit var port: android.widget.EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("پینگ و DNS")
        host = edit("آدرس یا IP، مثلاً google.com")
        port = edit("پورت (پیش‌فرض ۴۴۳)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("443") }
        col.add(host, t = 8)
        col.add(port, t = 8)
        fun btn(t: String, filled: Boolean, f: () -> Unit) = goldBtn(t, filled) { if (host.text.isBlank()) toast("آدرس را وارد کن") else f() }
        val r1 = LinearLayout(this)
        r1.add(btn("پینگ", true) { ping() }, 0, -2, 0, 0, 4, 0, 1f)
        r1.add(btn("جستجوی DNS", true) { dns() }, 0, -2, 4, 0, 0, 0, 1f)
        col.add(r1, t = 10)
        val r2 = LinearLayout(this)
        r2.add(btn("بررسی پورت", false) { checkPort() }, 0, -2, 0, 0, 4, 0, 1f)
        r2.add(btn("پورت‌های رایج", false) { scan() }, 0, -2, 4, 0, 0, 0, 1f)
        col.add(r2, t = 8)
        val c = card()
        out = tv("", 12f, T.text).apply { typeface = android.graphics.Typeface.MONOSPACE; textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START; setTextIsSelectable(true) }
        c.addView(out)
        col.add(c, t = 12)
    }

    private fun h() = host.text.toString().trim().removePrefix("https://").removePrefix("http://").substringBefore('/')
    private fun p() = port.text.toString().toIntOrNull() ?: 443
    private fun log(s: String) = ui { out.append(s + "\n") }
    private fun clear() = ui { out.text = "" }

    private fun ping() {
        val hh = h(); val pp = p()
        clear()
        bg {
            val ip = try { InetAddress.getByName(hh) } catch (_: Exception) { log("آدرس پیدا نشد"); return@bg }
            log("پینگ TCP به ${ip.hostAddress}:$pp")
            val ts = ArrayList<Long>()
            for (i in 1..5) {
                val t0 = System.nanoTime()
                try {
                    Socket().use { it.connect(InetSocketAddress(ip, pp), 3000) }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    ts.add(ms); log("$i) $ms ms")
                } catch (_: Exception) { log("$i) timeout") }
                Thread.sleep(250)
            }
            if (ts.isNotEmpty()) log("کمترین ${ts.min()} · میانگین ${ts.sum() / ts.size} · بیشترین ${ts.max()} ms · گم‌شده ${5 - ts.size}")
        }
    }

    private fun dns() {
        val hh = h()
        clear()
        bg {
            val t0 = System.nanoTime()
            val sys = try { InetAddress.getAllByName(hh).map { it.hostAddress ?: "" } } catch (_: Exception) { emptyList() }
            val ms = (System.nanoTime() - t0) / 1_000_000
            log("DNS شبکه (${ms} ms):")
            if (sys.isEmpty()) log("  پاسخی نیامد") else sys.forEach { log("  $it") }
            val j = Net.get("https://1.1.1.1/dns-query?name=$hh&type=A", 100_000, 6000, "application/dns-json")
            log("")
            log("DNS امن Cloudflare:")
            val safe = ArrayList<String>()
            try {
                val arr = JSONObject(j ?: "{}").optJSONArray("Answer")
                if (arr != null) for (i in 0 until arr.length()) { val a = arr.getJSONObject(i); if (a.optInt("type") == 1) safe.add(a.optString("data")) }
            } catch (_: Exception) {}
            if (safe.isEmpty()) log("  پاسخی نیامد") else safe.forEach { log("  $it") }
            val sysV4 = sys.filter { !it.contains(':') }
            if (safe.isNotEmpty() && sysV4.isNotEmpty() && sysV4.none { it in safe }) {
                log("")
                log("⚠ جواب‌ها فرق دارد. ممکن است DNS شبکهٔ تو دستکاری یا فیلتر شده باشد (البته سایت‌های بزرگ چند IP دارند).")
            }
        }
    }

    private fun checkPort() {
        val hh = h(); val pp = p()
        clear()
        bg {
            val t0 = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(hh, pp), 4000) }
                log("پورت $pp باز است (${(System.nanoTime() - t0) / 1_000_000} ms)")
            } catch (_: Exception) { log("پورت $pp بسته است یا جواب نمی‌دهد") }
        }
    }

    private fun scan() {
        val hh = h()
        clear()
        log("اسکن پورت‌های رایج $hh (فقط روی سرور خودت استفاده کن)")
        bg {
            val ports = listOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 465, 587, 993, 995, 3306, 3389, 5432, 8080, 8443)
            val ex = Executors.newFixedThreadPool(9)
            val res = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
            for (pt in ports) ex.execute { res[pt] = try { Socket().use { it.connect(InetSocketAddress(hh, pt), 1500) }; true } catch (_: Exception) { false } }
            ex.shutdown(); ex.awaitTermination(30, TimeUnit.SECONDS)
            val open = ports.filter { res[it] == true }
            log(if (open.isEmpty()) "هیچ پورتی باز نبود" else "پورت‌های باز: " + open.joinToString(", "))
        }
    }
}

class SiteCheckActivity : Base() {
    private val sites = listOf(
        "Google" to "google.com", "YouTube" to "youtube.com", "Instagram" to "instagram.com", "Telegram" to "telegram.org",
        "WhatsApp" to "whatsapp.com", "X (Twitter)" to "x.com", "GitHub" to "github.com", "Wikipedia" to "wikipedia.org",
        "Claude" to "claude.ai", "ChatGPT" to "chatgpt.com", "Discord" to "discord.com", "Spotify" to "spotify.com",
        "Netflix" to "netflix.com", "Cloudflare" to "cloudflare.com", "Play Store" to "play.google.com",
        "آپارات" to "aparat.com", "دیجی‌کالا" to "digikala.com"
    )
    private val dots = HashMap<String, View>()
    private val infos = HashMap<String, TextView>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("دسترسی سایت‌ها")
        col.add(label("بررسی می‌کند هر سایت از همین اینترنتِ تو باز می‌شود یا نه و چقدر طول می‌کشد.").apply { gravity = Gravity.CENTER }, t = 2)
        col.add(goldBtn("بررسی همه") { checkAll() }, t = 10)
        val e = edit("سایت دلخواه، مثلاً example.com")
        col.add(e, t = 12)
        col.add(goldBtn("بررسی این سایت", false) {
            val d = cleanHost(e.text.toString())
            if (d.isEmpty()) return@goldBtn
            if (!dots.containsKey(d)) { col.add(row(d, d), t = 8) }
            probe(d)
        }, t = 8)
        for ((n, d) in sites) col.add(row(n, d), t = 8)
    }

    private fun row(name: String, d: String): View {
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val dot = View(this).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(T.stroke) } }
        c.add(dot, 12, 12, r = 12)
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(tv(name, 14f, T.text, true))
        tx.addView(tv(d, 11f, T.sub).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START })
        c.add(tx, 0, -2, weight = 1f)
        val info = tv("—", 13f, T.sub)
        c.addView(info)
        c.setOnClickListener { probe(d) }
        dots[d] = dot; infos[d] = info
        return c
    }

    private fun checkAll() {
        val ex = Executors.newFixedThreadPool(6)
        for ((_, d) in sites) ex.execute { probe(d) }
        ex.shutdown()
    }

    private fun probe(d: String) {
        ui { infos[d]?.text = "…"; infos[d]?.setTextColor(T.sub) }
        bg {
            val t0 = System.nanoTime()
            var state = "closed"
            try {
                val cn = URL("https://$d/").openConnection() as HttpURLConnection
                cn.connectTimeout = 6000; cn.readTimeout = 6000
                cn.instanceFollowRedirects = false
                cn.setRequestProperty("User-Agent", Net.UA)
                cn.responseCode
                val loc = cn.getHeaderField("Location") ?: ""
                state = if (loc.contains("10.10.34.") || loc.contains("peyvandha")) "filtered" else "open"
                cn.disconnect()
            } catch (_: javax.net.ssl.SSLException) { state = "tls" } catch (_: Exception) { state = "closed" }
            val ms = (System.nanoTime() - t0) / 1_000_000
            ui {
                val ok = state == "open"
                (dots[d]?.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (ok) T.ok else T.bad)
                infos[d]?.text = when (state) { "open" -> "باز · $ms ms"; "filtered" -> "فیلتر"; "tls" -> "خطای TLS"; else -> "بسته" }
                infos[d]?.setTextColor(okColor(ok))
            }
        }
    }
}
