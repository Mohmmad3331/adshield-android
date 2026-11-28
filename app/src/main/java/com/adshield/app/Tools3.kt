package com.adshield.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class LinkToolsActivity : Base() {
    private lateinit var input: EditText
    private lateinit var out: TextView
    private var result = ""

    private val junk = setOf("fbclid", "gclid", "gclsrc", "dclid", "igshid", "igsh", "yclid", "msclkid", "mc_cid", "mc_eid", "_ga", "_gl",
        "ref_src", "ref_url", "si", "feature", "spm", "share_id", "mibextid", "wt_mc", "oly_enc_id", "oly_anon_id", "ttclid", "twclid", "fb_action_ids")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("ابزار لینک")
        col.add(label("لینک را بچسبان. می‌توانی از هر برنامه‌ای هم «اشتراک‌گذاری» کنی و «سپر» را انتخاب کنی.").apply { gravity = Gravity.CENTER }, t = 2)
        input = edit("https://...", true, true)
        col.add(input, t = 12)
        val given = intent.getStringExtra("text")
        if (given != null) input.setText(Regex("https?://\\S+").find(given)?.value ?: given)
        val r = LinearLayout(this)
        r.add(goldBtn("پاک کردن ردیاب") { clean() }, 0, -2, 0, 0, 4, 0, 1f)
        r.add(goldBtn("باز کردن لینک کوتاه") { expand() }, 0, -2, 4, 0, 0, 0, 1f)
        col.add(r, t = 10)
        val c = card()
        out = tv("", 13f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START; setTextIsSelectable(true) }
        c.addView(out)
        col.add(c, t = 12)
        val a = LinearLayout(this)
        a.add(goldBtn("کپی", false) { if (result.isNotEmpty()) copy(result) }, 0, -2, 0, 0, 3, 0, 1f)
        a.add(goldBtn("اشتراک", false) { if (result.isNotEmpty()) shareText(result) }, 0, -2, 3, 0, 3, 0, 1f)
        a.add(goldBtn("باز کردن", false) { if (result.isNotEmpty()) try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result))) } catch (_: Exception) { toast("بازشدنی نیست") } }, 0, -2, 3, 0, 3, 0, 1f)
        a.add(goldBtn("دانلود", false) { if (result.isNotEmpty()) startActivity(Intent(this, DownloaderActivity::class.java).putExtra("url", result)) }, 0, -2, 3, 0, 0, 0, 1f)
        col.add(a, t = 10)
        if (given != null) clean()
    }

    private fun current(): String {
        val t = input.text.toString().trim()
        return Regex("https?://\\S+").find(t)?.value ?: normUrl(t)
    }

    private fun show(s: String, res: String) { result = res; out.text = s }

    private fun clean() {
        if (input.text.isBlank()) { toast("لینک را وارد کن"); return }
        val u = try { Uri.parse(current()) } catch (_: Exception) { toast("لینک معتبر نیست"); return }
        if (u.isOpaque) { toast("لینک معتبر نیست"); return }
        val host = (u.host ?: "").lowercase()
        val xSite = host.endsWith("twitter.com") || host.endsWith("x.com")
        val b = u.buildUpon().clearQuery()
        var removed = 0
        for (n in u.queryParameterNames) {
            val ln = n.lowercase()
            val bad = ln.startsWith("utm_") || ln.startsWith("pk_") || ln.startsWith("hsa_") || ln in junk || (xSite && (ln == "s" || ln == "t"))
            if (bad) { removed++; continue }
            for (v in u.getQueryParameters(n)) b.appendQueryParameter(n, v)
        }
        val res = b.build().toString()
        show(res + "\n\n" + (if (removed == 0) "ردیابی پیدا نشد" else "$removed پارامتر ردیابی حذف شد"), res)
    }

    private fun expand() {
        if (input.text.isBlank()) { toast("لینک را وارد کن"); return }
        val start = current()
        show("در حال بررسی ...", "")
        bg {
            var cur = start
            val sb = StringBuilder()
            var ok = true
            for (i in 1..10) {
                try {
                    val cn = URL(cur).openConnection() as HttpURLConnection
                    cn.instanceFollowRedirects = false
                    cn.connectTimeout = 8000; cn.readTimeout = 8000
                    cn.setRequestProperty("User-Agent", Net.UA)
                    val code = cn.responseCode
                    val loc = cn.getHeaderField("Location")
                    cn.disconnect()
                    if (code in 300..399 && loc != null) {
                        val next = URL(URL(cur), loc).toString()
                        sb.append("$i) $code → $next\n")
                        cur = next
                    } else { sb.append("$i) $code · مقصد نهایی\n"); break }
                } catch (e: Exception) { sb.append("$i) خطا: ${e.message}\n"); ok = false; break }
            }
            val finalUrl = cur
            ui { show("$finalUrl\n\n$sb", if (ok) finalUrl else "") }
        }
    }
}

class QrActivity : Base() {
    private var bmp: Bitmap? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ensureStorage()
        val col = screen("QR ساز")
        val e = edit("متن، لینک، شمارهٔ تلفن، پسورد وای‌فای ...", false, true)
        col.add(e, t = 8)
        val img = ImageView(this).apply { setBackgroundColor(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val holder = LinearLayout(this).apply { gravity = Gravity.CENTER }
        holder.add(img, 260, 260)
        col.add(goldBtn("ساخت QR") {
            val t = e.text.toString()
            if (t.isBlank()) { toast("متنی وارد کن"); return@goldBtn }
            try {
                val hints = mapOf(com.google.zxing.EncodeHintType.MARGIN to 1, com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
                val m = com.google.zxing.qrcode.QRCodeWriter().encode(t, com.google.zxing.BarcodeFormat.QR_CODE, 800, 800, hints)
                val px = IntArray(800 * 800)
                for (y in 0 until 800) for (x in 0 until 800) px[y * 800 + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
                val bm = Bitmap.createBitmap(px, 800, 800, Bitmap.Config.ARGB_8888)
                bmp = bm
                img.setImageBitmap(bm)
            } catch (ex: Exception) { toast("متن برای QR زیادی بلند است") }
        }, t = 10)
        col.add(holder, t = 14)
        col.add(goldBtn("ذخیره در گالری", false) {
            val bm = bmp
            if (bm == null) { toast("اول QR بساز"); return@goldBtn }
            val r = try { MediaStore.Images.Media.insertImage(contentResolver, bm, "QR-" + System.currentTimeMillis(), "AdShield") } catch (_: Exception) { null }
            toast(if (r != null) "در گالری ذخیره شد" else "ذخیره نشد (مجوز ذخیره‌سازی را بده)")
        }, t = 10)
    }
}

class TextToolsActivity : Base() {
    private lateinit var input: EditText
    private lateinit var out: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = screen("متن و رمز")
        input = edit("متن را اینجا بنویس", false, true)
        col.add(input, t = 8)
        fun grid(items: List<Pair<String, () -> Unit>>) {
            var i = 0
            while (i < items.size) {
                val r = LinearLayout(this)
                for (k in 0..1) {
                    val it2 = items.getOrNull(i + k)
                    if (it2 == null) { r.add(View(this), 0, 1, weight = 1f); continue }
                    r.add(goldBtn(it2.first, false) { it2.second() }, 0, -2, if (k == 1) 4 else 0, 0, if (k == 0) 4 else 0, 0, 1f)
                }
                col.add(r, t = 8)
                i += 2
            }
        }
        grid(listOf(
            "Base64 رمزگذاری" to { doIt { Base64.encodeToString(txt().toByteArray(), Base64.NO_WRAP) } },
            "Base64 رمزگشایی" to { doIt { String(Base64.decode(txt().trim(), Base64.DEFAULT)) } },
            "URL رمزگذاری" to { doIt { URLEncoder.encode(txt(), "UTF-8") } },
            "URL رمزگشایی" to { doIt { URLDecoder.decode(txt(), "UTF-8") } },
            "MD5" to { doIt { hash("MD5") } },
            "SHA-1" to { doIt { hash("SHA-1") } },
            "SHA-256" to { doIt { hash("SHA-256") } },
            "JSON مرتب" to { doIt { pretty() } },
            "شمارش متن" to { doIt { val t = txt(); "نویسه: ${t.length}\nکلمه: ${t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size}\nخط: ${t.lines().size}" } },
            "رمز ۱۶ حرفی" to { doIt { pass(16) } },
            "رمز ۲۴ حرفی" to { doIt { pass(24) } },
            "رمز ۳۲ حرفی" to { doIt { pass(32) } }
        ))
        val c = card()
        out = tv("", 13f, T.text).apply { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START; setTextIsSelectable(true) }
        c.addView(out)
        col.add(c, t = 12)
        col.add(goldBtn("کپی نتیجه") { if (out.text.isNotEmpty()) copy(out.text.toString()) }, t = 10)
    }

    private fun txt() = input.text.toString()

    private fun doIt(f: () -> String) {
        try { out.text = f() } catch (_: Exception) { out.text = "ورودی معتبر نیست" }
    }

    private fun hash(alg: String): String = MessageDigest.getInstance(alg).digest(txt().toByteArray()).joinToString("") { "%02x".format(it) }

    private fun pretty(): String {
        val t = txt().trim()
        return if (t.startsWith("[")) JSONArray(t).toString(2) else JSONObject(t).toString(2)
    }

    private fun pass(n: Int): String {
        val chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789!@#%&*?"
        val r = SecureRandom()
        return (1..n).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }
}
