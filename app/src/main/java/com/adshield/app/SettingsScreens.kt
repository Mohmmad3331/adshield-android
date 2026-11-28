package com.adshield.app

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.text.Editable
import android.text.TextWatcher
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ListsActivity : Base() {
    private var status: TextView? = null
    private var busy = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        build()
    }

    private fun build() {
        val col = screen("لیست‌های فیلتر")
        status = tv("${String.format(Locale.US, "%,d", Blocklist.size)} دامنه بارگذاری شده", 13f, T.sub).apply { gravity = Gravity.CENTER }
        col.add(status!!, t = 2)
        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        for (f in Lists.all) {
            val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(tv(f.name, 15f, T.text, true))
            tx.addView(tv(f.desc, 12f, T.sub))
            val up = Store.listUpdated(f.id)
            tx.addView(tv(if (up > 0) "آخرین دریافت: " + fmt.format(Date(up)) else "هنوز دریافت نشده", 11f, T.sub))
            c.add(tx, 0, -2, weight = 1f)
            c.addView(Switch(this).apply { style(); isChecked = Store.listEnabled(f); setOnCheckedChangeListener { _, v -> Store.setListEnabled(f, v); bg { Blocklist.reload(this@ListsActivity); ui { refreshCount() } } } })
            col.add(c, t = 10)
        }
        col.add(tv("لیست دلخواه (لینک فایل hosts یا فهرست دامنه)", 13f, T.accent, true), t = 16)
        for (u in Store.customLists()) {
            val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            c.add(tv(u, 12f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START }, 0, -2, weight = 1f)
            c.addView(IconView(this, "trash", T.bad, 22).apply { setOnClickListener { Store.removeCustomList(u); recreate() } })
            col.add(c, t = 8)
        }
        col.add(iconBtn("افزودن لیست", "plus", false) {
            ask("لینک لیست", "https://...") { v -> if (v.startsWith("http")) { Store.addCustomList(v); recreate() } else toast("لینک معتبر نیست") }
        }, t = 10)
        col.add(iconBtn("دریافت و به‌روزرسانی همه", "download", true) { update() }, t = 14)
    }

    private fun refreshCount() { status?.text = "${String.format(Locale.US, "%,d", Blocklist.size)} دامنه بارگذاری شده" }

    private fun update() {
        if (busy) return
        busy = true
        bg {
            val r = Blocklist.update(this) { m -> ui { status?.text = m } }
            busy = false
            ui { toast(if (r.second == 0) "همه به‌روز شد" else "${r.first} موفق، ${r.second} ناموفق"); recreate() }
        }
    }
}

class DomainsActivity : Base() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val white = intent.getStringExtra("kind") != "black"
        val col = screen(if (white) "لیست سفید" else "لیست بلاک دلخواه")
        col.add(tv(if (white) "دامنه‌هایی که هرگز مسدود نمی‌شوند (زیردامنه‌ها هم شامل می‌شوند)" else "دامنه‌هایی که خودت می‌خواهی مسدود شوند", 12f, T.sub).apply { gravity = Gravity.CENTER }, t = 2)
        val e = edit("مثلاً example.com")
        col.add(e, t = 12)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            list.removeAllViews()
            val s = (if (white) Store.white else Store.black).toList().sorted()
            if (s.isEmpty()) list.add(tv("خالی است", 13f, T.sub).apply { gravity = Gravity.CENTER }, t = 10)
            for (d in s) {
                val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                c.add(tv(d, 14f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START }, 0, -2, weight = 1f)
                c.addView(IconView(this@DomainsActivity, "trash", T.bad, 22).apply {
                    setOnClickListener { if (white) Store.removeWhite(d) else Store.removeBlack(d); fill() }
                })
                list.add(c, t = 8)
            }
        }
        col.add(goldBtn("افزودن") {
            val d = cleanHost(e.text.toString())
            if (d.length < 3 || !d.contains('.')) { toast("دامنه معتبر نیست"); return@goldBtn }
            if (white) Store.addWhite(d) else Store.addBlack(d)
            e.setText(""); fill()
        }, t = 10)
        col.add(list, t = 6)
        fill()
    }
}

class AppsActivity : Base() {
    private val chosen = HashSet<String>()
    private val rows = ArrayList<Pair<String, View>>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        chosen.addAll(Store.bypass())
        val col = screen("برنامه‌های مستثنی")
        col.add(tv("برنامه‌های انتخاب‌شده از فیلتر خارج می‌شوند (مثلاً بانک‌ها یا بازی‌ها)", 12f, T.sub).apply { gravity = Gravity.CENTER }, t = 2)
        val search = edit("جستجوی برنامه", false)
        col.add(search, t = 12)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(box, t = 8)
        box.add(tv("در حال بارگذاری ...", 13f, T.sub).apply { gravity = Gravity.CENTER })
        bg {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(intent, 0)
                .map { Triple(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
                .filter { it.first != packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
            ui {
                box.removeAllViews()
                for ((pkg, name, icon) in apps) {
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
                    r.add(ImageView(this).apply { setImageDrawable(icon) }, 36, 36, r = 12)
                    r.add(tv(name, 14f, T.text), 0, -2, weight = 1f)
                    val cb = CheckBox(this).apply { style(); isChecked = pkg in chosen; setOnCheckedChangeListener { _, v -> if (v) chosen.add(pkg) else chosen.remove(pkg); save() } }
                    r.addView(cb)
                    r.setOnClickListener { cb.isChecked = !cb.isChecked }
                    box.addView(r)
                    rows.add(name.lowercase() to r)
                }
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                for ((n, v) in rows) v.visibility = if (q.isEmpty() || n.contains(q)) View.VISIBLE else View.GONE
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    private fun save() { Store.setBypass(chosen.toSet()) }

    override fun onPause() {
        super.onPause()
        save()
        if (AdVpnService.active) startService(Intent(this, AdVpnService::class.java).setAction(AdVpnService.ACTION_START))
    }
}
