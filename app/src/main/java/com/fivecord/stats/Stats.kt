package com.fivecord.stats

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import com.fivecord.App
import java.util.Calendar

/**
 * Usage stats, kept only on this phone (nothing is sent anywhere): messages sent, characters
 * typed, files and megabytes uploaded, time in calls, reactions, time with 12Cord open, and which
 * days you used it. Counted from what you do in the app; Discord's servers aren't asked.
 */
object Stats {
    private const val PREFS = "twelve_stats"
    /** Bumps whenever a number changes, so Compose screens showing stats redraw. */
    val version = mutableIntStateOf(0)

    private fun sp(c: Context = App.get()): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic fun enabled(c: Context = App.get()) = sp(c).getBoolean("enabled", true)
    @JvmStatic fun setEnabled(c: Context, on: Boolean) { sp(c).edit().putBoolean("enabled", on).apply(); version.intValue++ }

    private fun add(key: String, n: Long) {
        val c = App.get() ?: return
        if (!enabled(c)) return
        val s = sp(c)
        val today = dayKey(System.currentTimeMillis())
        val e = s.edit().putLong(key, s.getLong(key, 0) + n)
        if (!s.contains("since")) e.putLong("since", System.currentTimeMillis())
        e.putLong("day_$key$today", s.getLong("day_$key$today", 0) + n)
        val days = s.getStringSet("days", emptySet())!!
        if (today !in days) e.putStringSet("days", days + today)
        e.apply()
        App.main().post { version.intValue++ }
    }

    @JvmStatic fun messageSent(chars: Int) { add(MESSAGES, 1); add(CHARS, chars.toLong()) }
    @JvmStatic fun uploaded(files: Int, bytes: Long) { add(FILES, files.toLong()); add(BYTES, bytes) }
    @JvmStatic fun reaction() = add(REACTIONS, 1)
    @JvmStatic fun callEnded(ms: Long) { if (ms > 0) { add(CALL_MS, ms); add(CALLS, 1) } }
    @JvmStatic fun appTime(ms: Long) { if (ms in 1..(12 * 3600_000L)) add(APP_MS, ms) }
    @JvmStatic fun opened() = add(OPENS, 1)

    @JvmStatic fun get(key: String): Long = sp().getLong(key, 0)
    @JvmStatic fun today(key: String): Long = sp().getLong("day_$key" + dayKey(System.currentTimeMillis()), 0)
    @JvmStatic fun daysActive(): Int = sp().getStringSet("days", emptySet())!!.size
    @JvmStatic fun since(): Long = sp().getLong("since", 0)

    /** The last [n] days of one counter, oldest first (for the little bar chart). */
    @JvmStatic fun lastDays(key: String, n: Int): List<Long> {
        val s = sp()
        val cal = Calendar.getInstance()
        val out = ArrayList<Long>()
        cal.add(Calendar.DAY_OF_YEAR, -(n - 1))
        repeat(n) {
            out += s.getLong("day_$key" + dayKey(cal.timeInMillis), 0)
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    @JvmStatic fun reset(c: Context) { sp(c).edit().clear().apply(); version.intValue++ }

    private fun dayKey(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return "%04d%02d%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** "1.4 GB", "820 MB", "12 KB". */
    @JvmStatic fun bytes(b: Long): String = when {
        b >= 1L shl 30 -> "%.2f GB".format(b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
        b >= 1L shl 10 -> "${b shr 10} KB"
        else -> "$b B"
    }

    /** "3 h 12 min", "45 min", "20 s". */
    @JvmStatic fun duration(ms: Long): String {
        val m = ms / 60_000
        return when {
            m >= 60 -> "${m / 60} h ${m % 60} min"
            m >= 1 -> "$m min"
            else -> "${ms / 1000} s"
        }
    }

    const val MESSAGES = "messages"
    const val CHARS = "chars"
    const val FILES = "files"
    const val BYTES = "bytes"
    const val REACTIONS = "reactions"
    const val CALL_MS = "call_ms"
    const val CALLS = "calls"
    const val APP_MS = "app_ms"
    const val OPENS = "opens"
}
