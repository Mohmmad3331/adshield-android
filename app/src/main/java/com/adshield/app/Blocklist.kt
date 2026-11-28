package com.adshield.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object Blocklist {
    @Volatile private var set: HashSet<String> = HashSet()
    @Volatile var size = 0
    @Volatile var loading = false

    private fun valid(d: String): Boolean {
        if (d.length < 4 || d.length > 253 || !d.contains('.')) return false
        for (ch in d) if (!(ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '-' || ch == '_')) return false
        return true
    }

    fun parseLine(raw: String): String? {
        val l = raw.trim()
        if (l.isEmpty() || l[0] == '#' || l[0] == '!' || l[0] == '[' || l.startsWith("@@")) return null
        var d: String
        if (l.startsWith("||")) {
            val rest = l.substring(2)
            var end = rest.length
            for (i in rest.indices) { val c = rest[i]; if (c == '^' || c == '$' || c == '/' || c == '*' || c == ':') { end = i; break } }
            if (end < rest.length && rest[end] == '*') return null
            if (end < rest.length && rest[end] == '/') return null
            d = rest.substring(0, end)
        } else {
            val t = l.split(Regex("\\s+"))
            d = when {
                t.size >= 2 && (t[0] == "0.0.0.0" || t[0] == "127.0.0.1" || t[0] == "::" || t[0] == "::1") -> t[1]
                t.size == 1 -> t[0]
                else -> return null
            }
            val h = d.indexOf('#'); if (h >= 0) d = d.substring(0, h)
        }
        d = d.lowercase().trimEnd('.')
        if (d == "localhost" || d == "localhost.localdomain" || d == "local" || d == "broadcasthost") return null
        return if (valid(d)) d else null
    }

    fun listFile(c: Context, id: String): File = File(File(c.filesDir, "lists").apply { mkdirs() }, id + ".txt")

    private fun customId(u: String): String {
        val md = MessageDigest.getInstance("MD5").digest(u.toByteArray())
        return "c" + md.take(6).joinToString("") { "%02x".format(it) }
    }

    fun reload(c: Context) {
        loading = true
        try {
            val s = HashSet<String>(200_000)
            try {
                c.assets.open("builtin_blocklist.txt").bufferedReader().useLines { ls -> ls.forEach { parseLine(it)?.let { d -> s.add(d) } } }
            } catch (_: Exception) {}
            val ids = ArrayList<String>()
            Lists.all.filter { Store.listEnabled(it) }.forEach { ids.add(it.id) }
            Store.customLists().forEach { ids.add(customId(it)) }
            for (id in ids) {
                val f = listFile(c, id)
                if (!f.exists()) continue
                try { f.bufferedReader().useLines { ls -> ls.forEach { parseLine(it)?.let { d -> s.add(d) } } } } catch (_: Exception) {}
            }
            set = s
            size = s.size
        } finally { loading = false }
    }

    fun ensureLoaded(c: Context) { if (size == 0 && !loading) reload(c) }

    private fun match(s: Set<String>, host: String): Boolean {
        if (s.isEmpty()) return false
        var d = host
        while (true) {
            if (s.contains(d)) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
        }
    }

    fun isBlocked(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (match(Store.white, h)) return false
        if (match(Store.black, h)) return true
        return match(set, h)
    }

    private fun download(url: String, to: File): Boolean {
        val tmp = File(to.parentFile, to.name + ".tmp")
        return try {
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.connectTimeout = 15000; cn.readTimeout = 30000
            cn.setRequestProperty("User-Agent", "AdShield/1.0")
            cn.instanceFollowRedirects = true
            if (cn.responseCode != 200) return false
            cn.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() < 100) { tmp.delete(); return false }
            tmp.renameTo(to)
            true
        } catch (_: Exception) { tmp.delete(); false }
    }

    /** لیست‌های فعال را دانلود می‌کند. نتیجه: تعداد موفق و ناموفق */
    fun update(c: Context, progress: (String) -> Unit): Pair<Int, Int> {
        var ok = 0; var fail = 0
        for (f in Lists.all.filter { Store.listEnabled(it) }) {
            progress("در حال دریافت ${f.name} ...")
            if (download(f.url, listFile(c, f.id))) { ok++; Store.setListUpdated(f.id, System.currentTimeMillis()) } else fail++
        }
        for (u in Store.customLists()) {
            progress("در حال دریافت لیست دلخواه ...")
            if (download(u, listFile(c, customId(u)))) ok++ else fail++
        }
        progress("در حال بارگذاری ...")
        reload(c)
        return ok to fail
    }
}
