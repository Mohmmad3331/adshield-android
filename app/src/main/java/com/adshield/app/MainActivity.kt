package com.adshield.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WeekChart(c: Context) : View(c) {
    var data: List<Pair<String, Long>> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(cv: Canvas) {
        if (data.isEmpty()) return
        val w = width.toFloat(); val h = height.toFloat()
        val mx = maxOf(1L, data.maxOf { it.second }).toFloat()
        val n = data.size
        val slot = w / n
        val bw = slot * 0.5f
        val top = context.dpf(18f)
        val bottom = h - context.dpf(18f)
        p.textAlign = Paint.Align.CENTER
        p.textSize = context.dpf(10f)
        for (i in 0 until n) {
            val d = data[i]
            val cx = slot * i + slot / 2
            val bh = maxOf(context.dpf(2f), (d.second / mx) * (bottom - top))
            p.style = Paint.Style.FILL
            p.color = withAlpha(T.accent, if (i == n - 1) 255 else 130)
            cv.drawRoundRect(RectF(cx - bw / 2, bottom - bh, cx + bw / 2, bottom), context.dpf(4f), context.dpf(4f), p)
            p.color = T.sub
            cv.drawText(d.first, cx, h - context.dpf(4f), p)
            if (d.second > 0) {
                p.color = T.text
                cv.drawText(d.second.toString(), cx, bottom - bh - context.dpf(4f), p)
            }
        }
    }
}

class MainActivity : Base() {

    private lateinit var content: FrameLayout
    private lateinit var nav: NavView
    private var tab = 0
    private val h = Handler(Looper.getMainLooper())
    private var updating = false

    private var tvToday: TextView? = null
    private var tvTotal: TextView? = null
    private var tvPct: TextView? = null
    private var tvList: TextView? = null
    private var chart: WeekChart? = null

    private val tick = object : Runnable {
        override fun run() {
            refreshHome()
            h.postDelayed(this, 1500)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.navigationBarColor = T.nav
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 5)
        val root = FrameLayout(this)
        root.addView(GlowBg(this), FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        col.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        nav = NavView(this, listOf("سپر" to "shield", "ابزارها" to "tools", "گزارش" to "list", "تنظیمات" to "gear")) { show(it) }
        col.addView(nav, LinearLayout.LayoutParams(-1, -2))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        bg { Blocklist.ensureLoaded(this) }
        show(b?.getInt("tab") ?: 0)
        handleIncoming(intent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); handleIncoming(i) }

    private fun handleIncoming(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND && i.type == "text/plain") {
            val t = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            startActivity(Intent(this, LinkToolsActivity::class.java).putExtra("text", t))
        }
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab) }
    override fun onResume() { super.onResume(); h.post(tick); if (tab == 2 || tab == 3) show(tab) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick); Stats.flush() }

    private fun show(t: Int) {
        tab = t
        nav.sel = t
        nav.invalidate()
        content.removeAllViews()
        tvToday = null; tvTotal = null; tvPct = null; tvList = null; chart = null
        content.addView(when (t) { 0 -> homeView(); 1 -> toolsView(); 2 -> reportView(); else -> settingsView() })
    }

    private fun stat(title: String, valueView: TextView): LinearLayout = card().apply {
        addView(tv(title, 12f, T.sub))
        addView(valueView)
    }

    // ------------------------------------------------------------ Home
    private fun homeView(): View {
        val (sc, col) = pageScroll()
        val on = AdVpnService.active
        col.add(header("سپر", null))
        val power = PowerView(this).apply { this.on = on; setOnClickListener { toggle() } }
        col.add(power, -1, 250, t = 4)
        val st = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        if (on) st.addView(IconView(this, "check", Color.BLACK, 22).apply {
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(T.ok) }
        })
        st.addView(tv(if (on) "محافظت فعال است" else "محافظت خاموش است", 22f, if (on) T.ok else T.sub, true).apply { setPadding(dp(8), 0, 0, 0) })
        col.add(st)
        col.add(tv(if (on) "تبلیغات و ردیاب‌ها در همهٔ برنامه‌ها مسدود می‌شوند" else "برای روشن کردن دکمه را لمس کن", 13f, T.sub).apply { gravity = Gravity.CENTER })

        tvToday = tv("0", 24f, T.accent, true)
        tvTotal = tv("0", 24f, T.text, true)
        tvPct = tv("0٪", 24f, T.text, true)
        val row = LinearLayout(this)
        row.add(stat("امروز مسدود شد", tvToday!!), 0, -2, 0, 0, 6, 0, 1f)
        row.add(stat("کل مسدودشده", tvTotal!!), 0, -2, 6, 0, 0, 0, 1f)
        col.add(row, t = 14)

        val c2 = card()
        c2.addView(tv("۷ روز اخیر", 13f, T.sub))
        chart = WeekChart(this)
        c2.add(chart!!, -1, 130, t = 6)
        col.add(c2, t = 10)

        val c3 = card()
        val rr = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        rr.add(tv("سهم درخواست‌های مسدود امروز", 13f, T.sub), 0, -2, weight = 1f)
        rr.addView(tvPct)
        c3.addView(rr)
        tvList = tv("", 12f, T.sub).apply { setPadding(0, dp(8), 0, 0) }
        c3.addView(tvList)
        col.add(c3, t = 10)
        col.add(iconBtn("به‌روزرسانی لیست‌ها", "download", false) { updateLists() }, t = 10)
        col.add(tv("نکته: تبلیغات داخل ویدیوی یوتیوب و بعضی برنامه‌ها با DNS بسته نمی‌شوند.", 12f, T.sub).apply { gravity = Gravity.CENTER }, t = 10)
        refreshHome()
        return sc
    }

    private fun refreshHome() {
        if (tab != 0) return
        val tb = Stats.todayBlocked(); val tq = Stats.todayQueries()
        tvToday?.text = String.format(Locale.US, "%,d", tb)
        tvTotal?.text = String.format(Locale.US, "%,d", Stats.totalBlocked)
        tvPct?.text = (if (tq > 0) (tb * 100 / tq) else 0).toString() + "٪"
        if (!updating) tvList?.text = if (Blocklist.size > 0) "فیلتر: ${String.format(Locale.US, "%,d", Blocklist.size)} دامنه بارگذاری شده" else "لیست‌ها هنوز دانلود نشده‌اند. «به‌روزرسانی لیست‌ها» را بزن."
        chart?.data = Stats.week()
        chart?.invalidate()
    }

    private fun toggle() {
        if (AdVpnService.active) {
            startService(Intent(this, AdVpnService::class.java).setAction(AdVpnService.ACTION_STOP))
            h.postDelayed({ if (tab == 0) show(0) }, 400)
        } else {
            val i = VpnService.prepare(this)
            if (i != null) startActivityForResult(i, 1) else startVpn()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        if (rc == 1 && res == RESULT_OK) startVpn()
    }

    private fun startVpn() {
        startService(Intent(this, AdVpnService::class.java).setAction(AdVpnService.ACTION_START))
        val hasLists = Lists.all.any { Store.listEnabled(it) && Blocklist.listFile(this, it.id).exists() }
        if (!hasLists) updateLists()
        h.postDelayed({ if (tab == 0) show(0) }, 700)
    }

    private fun updateLists() {
        if (updating) return
        updating = true
        tvList?.text = "در حال شروع ..."
        bg {
            val r = Blocklist.update(this) { m -> ui { tvList?.text = m } }
            updating = false
            ui {
                toast(if (r.second == 0) "همهٔ لیست‌ها به‌روز شد" else "${r.first} لیست دریافت شد، ${r.second} ناموفق")
                refreshHome()
            }
        }
    }

    // ------------------------------------------------------------ Tools
    private data class Tool(val name: String, val desc: String, val icon: String, val cls: Class<*>)

    private fun toolsView(): View {
        val (sc, col) = pageScroll()
        col.add(header("جعبه‌ابزار", null))
        val tools = listOf(
            Tool("دانلودر", "دانلود فایل با لینک مستقیم", "download", DownloaderActivity::class.java),
            Tool("لینک‌یاب صفحه", "پیدا کردن لینک ویدیو، عکس و فایل در یک صفحه", "search", PageLinksActivity::class.java),
            Tool("تست سرعت", "پینگ، دانلود و آپلود", "speed", SpeedActivity::class.java),
            Tool("اطلاعات شبکه", "IP، کشور، DNS و وضعیت VPN", "wifi", NetInfoActivity::class.java),
            Tool("پینگ و DNS", "پینگ، جستجوی DNS و تست پورت", "server", PingActivity::class.java),
            Tool("دسترسی سایت‌ها", "کدام سایت‌ها باز می‌شوند؟", "globe", SiteCheckActivity::class.java),
            Tool("ابزار لینک", "باز کردن لینک کوتاه و پاک کردن ردیاب", "link", LinkToolsActivity::class.java),
            Tool("QR ساز", "ساخت کد QR از متن یا لینک", "qr", QrActivity::class.java),
            Tool("متن و رمز", "هش، Base64، رمز تصادفی", "shield", TextToolsActivity::class.java)
        )
        var i = 0
        while (i < tools.size) {
            val row = LinearLayout(this)
            for (k in 0..1) {
                val t = tools.getOrNull(i + k)
                if (t == null) { row.add(View(this), 0, 1, weight = 1f); continue }
                val c = card().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                    setOnClickListener { startActivity(Intent(this@MainActivity, t.cls)) }
                }
                c.addView(IconView(this, t.icon, T.accent, 34))
                c.add(tv(t.name, 15f, T.text, true).apply { gravity = Gravity.CENTER }, t = 8)
                c.add(tv(t.desc, 11f, T.sub).apply { gravity = Gravity.CENTER }, t = 2)
                row.add(c, 0, -1, if (k == 1) 5 else 0, 0, if (k == 0) 5 else 0, 0, 1f)
            }
            col.add(row, t = 10)
            i += 2
        }
        return sc
    }

    // ------------------------------------------------------------ Report
    private fun reportView(): View {
        val (sc, col) = pageScroll()
        col.add(header("گزارش", null))
        val top = Stats.topBlocked(10)
        val c1 = card()
        c1.addView(tv("بیشترین دامنه‌های مسدودشده", 14f, T.accent, true))
        if (top.isEmpty()) c1.add(tv("هنوز چیزی ثبت نشده", 13f, T.sub), t = 8)
        for ((d, n) in top) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            r.add(tv(d, 13f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, 0, -2, weight = 1f)
            r.addView(tv("$n", 13f, T.accent, true))
            r.setOnClickListener { domainDialog(d, true) }
            c1.add(r, t = 8)
        }
        col.add(c1, t = 4)

        val c2 = card()
        c2.addView(tv("آخرین درخواست‌ها (لمس کن تا اجازه یا بلاک کنی)", 14f, T.accent, true))
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val rec = Stats.recent().take(80)
        if (rec.isEmpty()) c2.add(tv("برنامه را روشن کن و کمی اینترنت بگرد", 13f, T.sub), t = 8)
        for (e in rec) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            r.add(View(this).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(if (e.blocked) T.bad else T.ok) } }, 8, 8, r = 8)
            r.add(tv(e.domain, 12f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, 0, -2, weight = 1f)
            r.addView(tv(fmt.format(Date(e.time)), 11f, T.sub))
            r.setPadding(0, dp(5), 0, dp(5))
            r.setOnClickListener { domainDialog(e.domain, e.blocked) }
            c2.addView(r)
        }
        col.add(c2, t = 10)
        col.add(iconBtn("پاک کردن آمار", "trash", false) {
            AlertDialog.Builder(this).setMessage("همهٔ آمار و گزارش پاک شود؟").setPositiveButton("پاک کن") { _, _ -> Stats.reset(); show(2) }.setNegativeButton("لغو", null).show()
        }, t = 10)
        return sc
    }

    private fun domainDialog(d: String, blocked: Boolean) {
        val items = if (blocked) arrayOf("اجازه بده (لیست سفید)", "کپی دامنه") else arrayOf("بلاک کن", "کپی دامنه")
        AlertDialog.Builder(this).setTitle(d).setItems(items) { _, w ->
            if (w == 0) {
                if (blocked) { Store.addWhite(d); toast("به لیست سفید اضافه شد") } else { Store.addBlack(d); toast("به لیست بلاک اضافه شد") }
            } else copy(d)
        }.show()
    }

    // ------------------------------------------------------------ Settings
    private fun row(title: String, sub: String, icon: String, onClick: () -> Unit): LinearLayout {
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isClickable = true; setOnClickListener { onClick() } }
        c.add(IconView(this, icon, T.accent, 26), r = 12)
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(tv(title, 15f, T.text, true))
        tx.addView(tv(sub, 12f, T.sub))
        c.add(tx, 0, -2, weight = 1f)
        c.addView(IconView(this, "chev", T.sub, 20))
        return c
    }

    private fun settingsView(): View {
        val (sc, col) = pageScroll()
        col.add(header("تنظیمات", null))
        val cur = Ups.all.firstOrNull { it.id == Store.upstream } ?: Ups.all[0]
        col.add(row("سرور DNS", cur.name + " · " + cur.desc, "server") { pickUpstream() }, t = 4)
        col.add(row("لیست‌های فیلتر", "انتخاب و به‌روزرسانی لیست‌ها", "list") { startActivity(Intent(this, ListsActivity::class.java)) }, t = 10)
        col.add(row("لیست سفید", "${Store.white.size} دامنه همیشه مجاز", "shieldcheck") { startActivity(Intent(this, DomainsActivity::class.java).putExtra("kind", "white")) }, t = 10)
        col.add(row("لیست بلاک دلخواه", "${Store.black.size} دامنه که خودت بستی", "alert") { startActivity(Intent(this, DomainsActivity::class.java).putExtra("kind", "black")) }, t = 10)
        col.add(row("برنامه‌های مستثنی", "${Store.bypass().size} برنامه بدون فیلتر", "tools") { startActivity(Intent(this, AppsActivity::class.java)) }, t = 10)
        val sw = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sw.add(tv("اعلان دائمی با دکمهٔ خاموش کردن", 14f, T.text), 0, -2, weight = 1f)
        sw.addView(Switch(this).apply { style(); isChecked = Store.notif; setOnCheckedChangeListener { _, v -> Store.notif = v } })
        col.add(sw, t = 10)
        val info = card()
        info.addView(tv("چند نکته", 14f, T.accent, true))
        info.add(tv("• اگر «DNS خصوصی» گوشی روشن است، برای کار کردن فیلتر آن را روی «خاموش» یا «خودکار» بگذار (تنظیمات › شبکه).\n• تبلیغات یوتیوب و تبلیغات هم‌دامنه با خود محتوا با DNS بسته نمی‌شوند.\n• اگر سایتی خراب شد، از «گزارش» دامنه‌اش را به لیست سفید ببر.", 12f, T.sub), t = 6)
        col.add(info, t = 10)
        return sc
    }

    private fun pickUpstream() {
        val names = Ups.all.map { it.name + "\n" + it.desc }.toTypedArray()
        val idx = Ups.all.indexOfFirst { it.id == Store.upstream }.coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("سرور DNS").setSingleChoiceItems(names, idx) { d, w ->
            val u = Ups.all[w]
            d.dismiss()
            if (u.id == "custom") {
                ask("DNS دلخواه", "مثلاً 1.1.1.1, 8.8.8.8", Store.customDns) { v -> Store.customDns = v; Store.upstream = "custom"; show(3) }
            } else { Store.upstream = u.id; show(3) }
        }.show()
    }
}
