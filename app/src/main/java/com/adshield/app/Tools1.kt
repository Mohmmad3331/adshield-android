package com.adshield.app

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.URLUtil
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun get(url: String, max: Int = 3_000_000, timeout: Int = 12000, accept: String? = null): String? {
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.connectTimeout = timeout; cn.readTimeout = timeout
            cn.setRequestProperty("User-Agent", UA)
            cn.setRequestProperty("Accept-Language", "en-US,en;q=0.8,fa;q=0.6")
            if (accept != null) cn.setRequestProperty("Accept", accept)
            cn.instanceFollowRedirects = true
            if (cn.responseCode >= 400) return null
            val out = java.io.ByteArrayOutputStream()
            cn.inputStream.use { i ->
                val buf = ByteArray(16384)
                while (out.size() < max) {
                    val n = i.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            out.toString("UTF-8")
        } catch (_: Exception) { null }
    }
}

class DownloaderActivity : Base() {
    private class RowViews(val box: LinearLayout, val title: TextView, val sub: TextView, val bar: ProgressBar)

    private lateinit var listBox: LinearLayout
    private val rows = HashMap<Long, RowViews>()
    private var first = true
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); h.postDelayed(this, 1000) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ensureStorage()
        val col = screen("دانلودر")
        col.add(label("لینک مستقیم فایل را بگذار. دانلود در پوشهٔ Download گوشی ذخیره می‌شود و با قطع و وصل شدن اینترنت ادامه پیدا می‌کند.").apply { gravity = Gravity.CENTER }, t = 2)
        val e = edit("https://example.com/file.zip")
        col.add(e, t = 12)
        val name = edit("نام فایل (اختیاری)", false)
        col.add(name, t = 8)
        intent.getStringExtra("url")?.let { e.setText(it) }
        val row = LinearLayout(this)
        row.add(goldBtn("شروع دانلود") { start(e.text.toString(), name.text.toString()); e.setText("") }, 0, -2, 0, 0, 6, 0, 1f)
        row.add(goldBtn("چسباندن", false) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
            if (t.isNotBlank()) e.setText(t.trim()) else toast("کلیپ‌بورد خالی است")
        }, 0, -2, 6, 0, 0, 0, 1f)
        col.add(row, t = 10)
        col.add(tv("دانلودها", 15f, T.accent, true), t = 18)
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(listBox, t = 6)
    }

    override fun onResume() { super.onResume(); h.post(tick) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }

    private fun start(urlIn: String, nameIn: String) {
        if (urlIn.isBlank()) { toast("لینک را وارد کن"); return }
        val url = normUrl(urlIn)
        val fn = nameIn.ifBlank { URLUtil.guessFileName(url, null, null) }
        try {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(fn)
                .setDescription("AdShield")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
            req.addRequestHeader("User-Agent", Net.UA)
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("دانلود شروع شد")
            h.postDelayed({ refresh() }, 400)
        } catch (e: Exception) { toast("خطا: " + (e.message ?: "نامشخص")) }
    }

    private fun refresh() {
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val c = try { dm.query(DownloadManager.Query()) } catch (_: Exception) { null } ?: return
        val seen = HashSet<Long>()
        c.use {
            var n = 0
            while (it.moveToNext() && n < 30) {
                n++
                val id = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val title = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "فایل"
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val mime = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE))
                val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                seen.add(id)
                val rv = rows.getOrPut(id) { makeRow(id, mime).also { r -> if (first) listBox.addView(r.box) else listBox.addView(r.box, 0) } }
                rv.title.text = title
                val pct = if (total > 0) (done * 100 / total).toInt() else 0
                rv.bar.progress = if (status == DownloadManager.STATUS_SUCCESSFUL) 100 else pct
                rv.sub.text = when (status) {
                    DownloadManager.STATUS_RUNNING -> "در حال دانلود · ٪$pct · ${fmtBytes(done)}" + (if (total > 0) " از ${fmtBytes(total)}" else "")
                    DownloadManager.STATUS_PENDING -> "در صف"
                    DownloadManager.STATUS_PAUSED -> "متوقف (منتظر شبکه) · ٪$pct"
                    DownloadManager.STATUS_SUCCESSFUL -> "کامل شد · ${fmtBytes(total)} · برای باز کردن لمس کن"
                    else -> "ناموفق (کد $reason)"
                }
                rv.sub.setTextColor(if (status == DownloadManager.STATUS_SUCCESSFUL) T.ok else if (status == DownloadManager.STATUS_FAILED) T.bad else T.sub)
            }
        }
        first = false
        val gone = rows.keys.filter { it !in seen }
        for (id in gone) { rows[id]?.let { listBox.removeView(it.box) }; rows.remove(id) }
    }

    private fun makeRow(id: Long, mime: String?): RowViews {
        val box = card().apply { setOnClickListener { openFile(id, mime) } }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = tv("", 14f, T.text, true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START }
        top.add(title, 0, -2, weight = 1f)
        top.addView(IconView(this, "trash", T.bad, 22).apply {
            setOnClickListener {
                AlertDialog.Builder(this@DownloaderActivity).setMessage("این دانلود (و فایلش) حذف شود؟")
                    .setPositiveButton("حذف") { _, _ -> (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(id) }
                    .setNegativeButton("لغو", null).show()
            }
        })
        box.addView(top)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        box.add(bar, -1, 8, t = 8)
        val sub = tv("", 12f, T.sub)
        box.add(sub, t = 6)
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, dp(10), 0, 0)
        box.layoutParams = lp
        return RowViews(box, title, sub, bar)
    }

    private fun openFile(id: Long, mime: String?) {
        try {
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val uri = dm.getUriForDownloadedFile(id) ?: run { toast("فایل هنوز آماده نیست"); return }
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { toast("برنامه‌ای برای باز کردن این فایل پیدا نشد") }
    }
}

class PageLinksActivity : Base() {
    private val exts = setOf("mp4", "m4v", "webm", "mkv", "mov", "avi", "3gp", "mp3", "m4a", "aac", "ogg", "wav", "flac", "pdf", "zip", "rar", "7z", "apk",
        "jpg", "jpeg", "png", "gif", "webp", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "m3u8")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("لینک‌یاب صفحه")
        col.add(label("آدرس یک صفحهٔ وب را بده تا لینک‌های مستقیم ویدیو، موسیقی، عکس و فایل‌هایش را پیدا کنم. فقط صفحه‌هایی که لینک را در خود HTML دارند جواب می‌دهند (سایت‌های ویدیویی بزرگ مثل یوتیوب پشتیبانی نمی‌شوند).").apply { gravity = Gravity.CENTER }, t = 2)
        val e = edit("https://example.com/page")
        col.add(e, t = 12)
        val status = label("").apply { gravity = Gravity.CENTER }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.add(goldBtn("جستجوی لینک‌ها") {
            val u = normUrl(e.text.toString())
            if (e.text.isBlank()) { toast("آدرس را وارد کن"); return@goldBtn }
            status.text = "در حال دریافت صفحه ..."
            box.removeAllViews()
            bg {
                val html = Net.get(u, 4_000_000)
                if (html == null) { ui { status.text = "صفحه باز نشد" } } else {
                    val links = extract(u, html)
                    ui {
                        status.text = if (links.isEmpty()) "لینک مستقیمی پیدا نشد" else "${links.size} لینک پیدا شد"
                        for (l in links.take(200)) box.add(linkRow(l), t = 8)
                    }
                }
            }
        }, t = 10)
        col.add(status, t = 10)
        col.add(box, t = 6)
        intent.getStringExtra("url")?.let { e.setText(it) }
    }

    private fun linkRow(l: String): View {
        val c = card().apply { isClickable = true }
        val name = Uri.parse(l).lastPathSegment ?: l
        c.addView(tv(name, 14f, T.text, true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START })
        c.addView(tv(Uri.parse(l).host ?: "", 11f, T.sub).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START })
        c.setOnClickListener {
            AlertDialog.Builder(this).setTitle(name).setItems(arrayOf("دانلود", "کپی لینک", "باز کردن در مرورگر")) { _, w ->
                when (w) {
                    0 -> startActivity(Intent(this, DownloaderActivity::class.java).putExtra("url", l))
                    1 -> copy(l)
                    else -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l))) } catch (_: Exception) { toast("بازشدنی نیست") }
                }
            }.show()
        }
        return c
    }

    private fun extract(base: String, raw: String): List<String> {
        val html = raw.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&")
        val found = LinkedHashSet<String>()
        val b = try { URL(base) } catch (_: Exception) { return emptyList() }
        fun consider(x: String) {
            val r = x.trim()
            if (r.isEmpty() || r.startsWith("data:") || r.startsWith("javascript:") || r.startsWith("#")) return
            val abs = try { URL(b, r).toString() } catch (_: Exception) { return }
            if (!abs.startsWith("http")) return
            val path = abs.substringBefore('?').substringBefore('#').lowercase()
            val ext = path.substringAfterLast('.', "")
            if (ext in exts) found.add(abs)
        }
        Regex("""(?:href|src|data-src|data-url|data-video|content|poster)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { consider(it.groupValues[1]) }
        Regex("""https?://[^\s"'<>()\\]+""", RegexOption.IGNORE_CASE).findAll(html).forEach { consider(it.value) }
        return found.toList()
    }
}
