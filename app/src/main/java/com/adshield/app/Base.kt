package com.adshield.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

open class Base : Activity() {

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = T.bg
        window.navigationBarColor = T.bg
    }

    fun toast(m: String) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show() }

    fun bg(block: () -> Unit) { Thread { try { block() } catch (_: Exception) {} }.start() }

    fun ui(block: () -> Unit) {
        if (isFinishing || isDestroyed) return
        runOnUiThread { try { block() } catch (_: Exception) {} }
    }

    fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rect(withAlpha(T.card, 235), T.stroke, 16)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    fun header(title: String, leftIcon: String? = "back", onLeft: (() -> Unit)? = null): View {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val left: View = if (leftIcon != null) IconView(this, leftIcon, T.text, 26).apply { setOnClickListener { if (onLeft != null) onLeft() else finish() } } else View(this)
        r.add(left, 44, 44)
        r.add(tv(title, 20f, T.text, true).apply { gravity = Gravity.CENTER; gold() }, 0, -2, weight = 1f)
        r.add(View(this), 44, 44)
        return r
    }

    fun pageScroll(): Pair<ScrollView, LinearLayout> {
        val sc = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(24)) }
        sc.addView(col)
        return Pair(sc, col)
    }

    /** صفحهٔ کامل با پس‌زمینه و سربرگ؛ ستون محتوا برگردانده می‌شود */
    fun screen(title: String): LinearLayout {
        val root = FrameLayout(this)
        root.addView(GlowBg(this), FrameLayout.LayoutParams(-1, -1))
        val (sc, col) = pageScroll()
        root.addView(sc, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        col.add(header(title))
        return col
    }

    fun edit(hint: String, ltr: Boolean = true, multi: Boolean = false): EditText = EditText(this).apply {
        this.hint = hint
        setHintTextColor(T.sub)
        setTextColor(T.text)
        textSize = 15f
        background = rect(withAlpha(T.card, 235), T.stroke, 12)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        if (ltr) { textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.START }
        if (multi) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 3; gravity = Gravity.TOP or Gravity.START }
        else { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine(true) }
    }

    fun label(t: String, size: Float = 13f, color: Int = T.sub): TextView = tv(t, size, color)

    fun copy(t: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AdShield", t))
        toast("کپی شد")
    }

    fun shareText(t: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)
        startActivity(Intent.createChooser(i, "اشتراک‌گذاری"))
    }

    fun ask(title: String, hint: String, def: String = "", onOk: (String) -> Unit) {
        val e = edit(hint)
        e.setText(def)
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("تأیید") { _, _ -> onOk(e.text.toString().trim()) }
            .setNegativeButton("لغو", null).show()
    }

    fun cleanHost(s: String): String {
        var d = s.trim().lowercase()
        d = d.removePrefix("https://").removePrefix("http://")
        d = d.substringBefore('/').substringBefore('?').substringBefore(':')
        return d.trimEnd('.')
    }

    fun normUrl(s: String): String {
        val t = s.trim()
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
    }

    fun fmtBytes(n: Long): String = when {
        n >= 1L shl 30 -> String.format("%.2f GB", n / 1073741824.0)
        n >= 1L shl 20 -> String.format("%.1f MB", n / 1048576.0)
        n >= 1L shl 10 -> String.format("%.0f KB", n / 1024.0)
        else -> "$n B"
    }

    fun okColor(ok: Boolean) = if (ok) T.ok else T.bad

    fun ensureStorage() {
        if (android.os.Build.VERSION.SDK_INT < 29 && checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf("android.permission.WRITE_EXTERNAL_STORAGE"), 9)
    }
}
