package com.adshield.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Stats.load()
    }
}

data class FList(val id: String, val name: String, val desc: String, val url: String, val def: Boolean)

data class Upstream(val id: String, val name: String, val desc: String, val servers: List<String>)

data class LogEntry(val time: Long, val domain: String, val blocked: Boolean)

object Lists {
    val all = listOf(
        FList("stevenblack", "StevenBlack", "تبلیغات، ردیاب و بدافزار (جامع و پرکاربرد)", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", true),
        FList("adguard", "AdGuard DNS", "فهرست رسمی AdGuard برای تبلیغات و ردیاب", "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt", true),
        FList("yoyo", "Peter Lowe", "فهرست کوچک و دقیق شبکه‌های تبلیغاتی", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext", false),
        FList("urlhaus", "URLhaus", "دامنه‌های بدافزار و سایت‌های مخرب", "https://urlhaus.abuse.ch/downloads/hostfile/", false)
    )
}

object Ups {
    val all = listOf(
        Upstream("system", "پیش‌فرض شبکه", "همان DNS که اینترنت شما می‌دهد (پیشنهادی)", emptyList()),
        Upstream("cf", "Cloudflare", "1.1.1.1 · سریع", listOf("1.1.1.1", "1.0.0.1")),
        Upstream("google", "Google", "8.8.8.8", listOf("8.8.8.8", "8.8.4.4")),
        Upstream("quad9", "Quad9", "9.9.9.9 · امنیتی", listOf("9.9.9.9", "149.112.112.112")),
        Upstream("adguard", "AdGuard DNS", "خودش هم تبلیغات را می‌بندد", listOf("94.140.14.14", "94.140.15.15")),
        Upstream("shecan", "شکن", "برای دور زدن تحریم", listOf("178.22.122.100", "185.51.200.2")),
        Upstream("electro", "الکترو", "برای دور زدن تحریم", listOf("78.157.42.100", "78.157.42.101")),
        Upstream("cfdoh", "Cloudflare رمزگذاری‌شده (DoH)", "ترافیک DNS دیده نمی‌شود", listOf("https://1.1.1.1/dns-query", "https://1.0.0.1/dns-query")),
        Upstream("gdoh", "Google رمزگذاری‌شده (DoH)", "ترافیک DNS دیده نمی‌شود", listOf("https://8.8.8.8/dns-query", "https://8.8.4.4/dns-query")),
        Upstream("custom", "دلخواه", "آدرس را خودت وارد کن", emptyList())
    )
}

object Store {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("adshield", Context.MODE_PRIVATE)
    }

    fun prefs(): SharedPreferences = sp

    var upstream: String
        get() = sp.getString("upstream", "system") ?: "system"
        set(v) { sp.edit().putString("upstream", v).apply() }

    var customDns: String
        get() = sp.getString("customDns", "") ?: ""
        set(v) { sp.edit().putString("customDns", v).apply() }

    var notif: Boolean
        get() = sp.getBoolean("notif", true)
        set(v) { sp.edit().putBoolean("notif", v).apply() }

    var wasOn: Boolean
        get() = sp.getBoolean("wasOn", false)
        set(v) { sp.edit().putBoolean("wasOn", v).apply() }

    fun listEnabled(f: FList): Boolean = sp.getBoolean("list_" + f.id, f.def)
    fun setListEnabled(f: FList, v: Boolean) { sp.edit().putBoolean("list_" + f.id, v).apply() }

    fun listUpdated(id: String): Long = sp.getLong("upd_$id", 0L)
    fun setListUpdated(id: String, t: Long) { sp.edit().putLong("upd_$id", t).apply() }

    private fun getSet(key: String): Set<String> = (sp.getString(key, "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    private fun putSet(key: String, s: Set<String>) { sp.edit().putString(key, s.joinToString("\n")).apply() }

    @Volatile var white: Set<String> = emptySet()
    @Volatile var black: Set<String> = emptySet()

    fun loadSets() {
        white = getSet("white"); black = getSet("black")
    }

    fun addWhite(d: String) { val s = white.toMutableSet(); s.add(d); white = s; putSet("white", s) }
    fun removeWhite(d: String) { val s = white.toMutableSet(); s.remove(d); white = s; putSet("white", s) }
    fun addBlack(d: String) { val s = black.toMutableSet(); s.add(d); black = s; putSet("black", s) }
    fun removeBlack(d: String) { val s = black.toMutableSet(); s.remove(d); black = s; putSet("black", s) }

    fun bypass(): Set<String> = getSet("bypass")
    fun setBypass(s: Set<String>) = putSet("bypass", s)

    fun customLists(): List<String> = getSet("customLists").toList()
    fun addCustomList(u: String) { putSet("customLists", getSet("customLists") + u) }
    fun removeCustomList(u: String) { putSet("customLists", getSet("customLists") - u) }
}

/** آمار و گزارش (در حافظه، با ذخیرهٔ دوره‌ای) */
object Stats {
    private val lock = Any()
    var totalBlocked = 0L
    var totalQueries = 0L
    val days = LinkedHashMap<String, LongArray>()
    private val log = ArrayDeque<LogEntry>()
    private val top = HashMap<String, Int>()
    private var dirty = 0
    private val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    fun today(): String = fmt.format(Date())

    fun load() {
        synchronized(lock) {
            val sp = Store.prefs()
            totalBlocked = sp.getLong("totalBlocked", 0L)
            totalQueries = sp.getLong("totalQueries", 0L)
            days.clear()
            (sp.getString("days", "") ?: "").split(";").forEach {
                val p = it.split(":")
                if (p.size == 3) days[p[0]] = longArrayOf(p[1].toLongOrNull() ?: 0L, p[2].toLongOrNull() ?: 0L)
            }
            top.clear()
            (sp.getString("top", "") ?: "").split(";").forEach {
                val i = it.lastIndexOf(':')
                if (i > 0) top[it.substring(0, i)] = it.substring(i + 1).toIntOrNull() ?: 0
            }
        }
        Store.loadSets()
    }

    fun flush() {
        synchronized(lock) {
            val keep = days.keys.sorted().takeLast(7)
            val ds = keep.joinToString(";") { k -> k + ":" + days[k]!![0] + ":" + days[k]!![1] }
            val ts = top.entries.sortedByDescending { it.value }.take(60).joinToString(";") { it.key + ":" + it.value }
            Store.prefs().edit().putLong("totalBlocked", totalBlocked).putLong("totalQueries", totalQueries)
                .putString("days", ds).putString("top", ts).apply()
            dirty = 0
        }
    }

    fun record(domain: String, blocked: Boolean) {
        var f = false
        synchronized(lock) {
            totalQueries++
            val d = days.getOrPut(today()) { longArrayOf(0L, 0L) }
            d[0]++
            if (blocked) { totalBlocked++; d[1]++; top[domain] = (top[domain] ?: 0) + 1 }
            log.addFirst(LogEntry(System.currentTimeMillis(), domain, blocked))
            while (log.size > 300) log.removeLast()
            dirty++
            if (dirty >= 40) f = true
        }
        if (f) flush()
    }

    fun recent(): List<LogEntry> = synchronized(lock) { log.toList() }
    fun topBlocked(n: Int): List<Pair<String, Int>> = synchronized(lock) { top.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value } }
    fun todayBlocked(): Long = synchronized(lock) { days[today()]?.get(1) ?: 0L }
    fun todayQueries(): Long = synchronized(lock) { days[today()]?.get(0) ?: 0L }

    /** آخرین ۷ روز: (برچسب، مسدودشده) */
    fun week(): List<Pair<String, Long>> = synchronized(lock) {
        val cal = java.util.Calendar.getInstance()
        val out = ArrayList<Pair<String, Long>>()
        for (i in 6 downTo 0) {
            val c = cal.clone() as java.util.Calendar
            c.add(java.util.Calendar.DAY_OF_YEAR, -i)
            val k = fmt.format(c.time)
            out.add(k.substring(6) to (days[k]?.get(1) ?: 0L))
        }
        out
    }

    fun reset() {
        synchronized(lock) { totalBlocked = 0; totalQueries = 0; days.clear(); log.clear(); top.clear() }
        flush()
    }
}
