package com.jarvis.live

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

object Tools {
    private class Spec(val name: String, val desc: String, val props: List<Triple<String, String, String>> = emptyList(), val required: List<String> = emptyList())

    private val specs = listOf(
        Spec("get_current_time_ist", "Get the exact current date and time in India (IST)."),
        Spec("set_alarm", "Set a wake-up alarm at a time of day in IST. Rings at the next occurrence.",
            listOf(Triple("hour", "integer", "Hour 0-23 in IST"), Triple("minute", "integer", "Minute 0-59"), Triple("label", "string", "Short alarm label")),
            listOf("hour", "minute")),
        Spec("set_timer", "Start a countdown timer.",
            listOf(Triple("seconds", "integer", "Total duration in seconds"), Triple("label", "string", "Short timer label")),
            listOf("seconds")),
        Spec("set_reminder", "Schedule a reminder with a message at a given IST time (optionally a date).",
            listOf(Triple("message", "string", "What to remind about"), Triple("hour", "integer", "Hour 0-23 in IST"), Triple("minute", "integer", "Minute 0-59"),
                Triple("date", "string", "Optional date DD/MM/YYYY in IST. Omit for today (or tomorrow if the time already passed).")),
            listOf("message", "hour", "minute")),
        Spec("add_todo", "Add an item to the to-do list.", listOf(Triple("task", "string", "The task")), listOf("task")),
        Spec("list_todos", "Read out the to-do list."),
        Spec("complete_todo", "Mark a to-do item as done.", listOf(Triple("task", "string", "Task text, part of it, or its number")), listOf("task")),
        Spec("delete_todo", "Delete a to-do item.", listOf(Triple("task", "string", "Task text, part of it, or its number")), listOf("task")),
        Spec("add_note", "Save a note.", listOf(Triple("text", "string", "Note text")), listOf("text")),
        Spec("list_notes", "Read out saved notes."),
        Spec("calculate", "Evaluate a maths expression exactly. Supports + - * / ^ % ( ) and sqrt().",
            listOf(Triple("expression", "string", "For example 12.5*(3+4)")), listOf("expression"))
    )

    /** Function declarations. Gemini wants UPPERCASE types, OpenAI-style wants lowercase. */
    fun declarations(gemini: Boolean): JSONArray {
        fun t(s: String) = if (gemini) s.uppercase() else s
        val arr = JSONArray()
        for (s in specs) {
            val d = JSONObject().put("name", s.name).put("description", s.desc)
            if (s.props.isNotEmpty() || !gemini) {
                val props = JSONObject()
                s.props.forEach { (n, ty, ds) -> props.put(n, JSONObject().put("type", t(ty)).put("description", ds)) }
                val params = JSONObject().put("type", t("object")).put("properties", props)
                if (s.required.isNotEmpty()) params.put("required", JSONArray(s.required))
                d.put("parameters", params)
            }
            arr.put(d)
        }
        return arr
    }

    fun exec(ctx: Context, name: String, a: JSONObject): String = when (name) {
        "get_current_time_ist" -> "Now in India (IST): ${Ist.summary()}"
        "set_alarm" -> alarm(ctx, a)
        "set_timer" -> timer(ctx, a)
        "set_reminder" -> reminder(ctx, a)
        "add_todo" -> addTodo(ctx, a.optString("task"))
        "list_todos" -> listTodos(ctx)
        "complete_todo" -> changeTodo(ctx, a.optString("task"), false)
        "delete_todo" -> changeTodo(ctx, a.optString("task"), true)
        "add_note" -> addNote(ctx, a.optString("text"))
        "list_notes" -> listNotes(ctx)
        "calculate" -> calc(a.optString("expression"))
        else -> "Unknown tool: $name"
    }

    // ---------- alarm / timer / reminder ----------
    private fun alarm(ctx: Context, a: JSONObject): String {
        val h = a.optInt("hour", -1); val m = a.optInt("minute", 0)
        if (h !in 0..23 || m !in 0..59) return "Invalid time"
        var t = Ist.now().withHour(h).withMinute(m).withSecond(0).withNano(0)
        if (!t.isAfter(Ist.now())) t = t.plusDays(1)
        val label = a.optString("label").ifBlank { "Alarm" }
        schedule(ctx, t.toInstant().toEpochMilli(), "Alarm: $label")
        return "Alarm set for ${Ist.dateStr(t)} ${Ist.clock24(t)} IST"
    }

    private fun timer(ctx: Context, a: JSONObject): String {
        val s = a.optInt("seconds", 0)
        if (s <= 0) return "Invalid duration"
        val label = a.optString("label").ifBlank { "Timer" }
        schedule(ctx, System.currentTimeMillis() + s * 1000L, "Timer: $label")
        return "Timer started for $s seconds"
    }

    private fun reminder(ctx: Context, a: JSONObject): String {
        val h = a.optInt("hour", -1); val m = a.optInt("minute", 0)
        if (h !in 0..23 || m !in 0..59) return "Invalid time"
        val ds = a.optString("date")
        var t = Ist.now().withHour(h).withMinute(m).withSecond(0).withNano(0)
        if (ds.isNotBlank()) {
            val d = try { LocalDate.parse(ds, DateTimeFormatter.ofPattern("dd/MM/yyyy")) } catch (e: Exception) { return "Invalid date, use DD/MM/YYYY" }
            t = t.withYear(d.year).withMonth(d.monthValue).withDayOfMonth(d.dayOfMonth)
            if (!t.isAfter(Ist.now())) return "That time has already passed"
        } else if (!t.isAfter(Ist.now())) t = t.plusDays(1)
        schedule(ctx, t.toInstant().toEpochMilli(), a.optString("message").ifBlank { "Reminder" })
        return "Reminder set for ${Ist.dateStr(t)} ${Ist.clock24(t)} IST"
    }

    private fun schedule(ctx: Context, whenMs: Long, text: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val id = (whenMs / 1000).toInt()
        val i = Intent(ctx, ReminderReceiver::class.java).putExtra("text", text).putExtra("id", id)
        val pi = PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(whenMs, pi), pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
        }
    }

    // ---------- to-do / notes ----------
    private fun data(ctx: Context) = ctx.getSharedPreferences("jarvis_data", Context.MODE_PRIVATE)
    private fun arr(ctx: Context, k: String) = try { JSONArray(data(ctx).getString(k, "[]")) } catch (e: Exception) { JSONArray() }

    private fun addTodo(ctx: Context, t: String): String {
        if (t.isBlank()) return "Empty task"
        val a = arr(ctx, "todos"); a.put(JSONObject().put("task", t).put("done", false))
        data(ctx).edit().putString("todos", a.toString()).apply()
        return "Added. You now have ${a.length()} items."
    }

    private fun listTodos(ctx: Context): String {
        val a = arr(ctx, "todos")
        if (a.length() == 0) return "The to-do list is empty."
        return (0 until a.length()).joinToString("; ") { i ->
            val o = a.getJSONObject(i); "${i + 1}. ${o.optString("task")}${if (o.optBoolean("done")) " (done)" else ""}"
        }
    }

    private fun changeTodo(ctx: Context, q: String, delete: Boolean): String {
        val a = arr(ctx, "todos")
        val n = q.trim().toIntOrNull()
        var idx = if (n != null && n in 1..a.length()) n - 1 else -1
        if (idx < 0) for (i in 0 until a.length()) if (a.getJSONObject(i).optString("task").contains(q.trim(), true)) { idx = i; break }
        if (idx < 0) return "No matching item found."
        val task = a.getJSONObject(idx).optString("task")
        val out = JSONArray()
        for (i in 0 until a.length()) {
            if (i == idx) { if (delete) continue; a.getJSONObject(i).put("done", true) }
            out.put(a.getJSONObject(i))
        }
        data(ctx).edit().putString("todos", out.toString()).apply()
        return (if (delete) "Deleted: " else "Marked done: ") + task
    }

    private fun addNote(ctx: Context, t: String): String {
        if (t.isBlank()) return "Empty note"
        val a = arr(ctx, "notes"); a.put(t)
        data(ctx).edit().putString("notes", a.toString()).apply()
        return "Note saved."
    }

    private fun listNotes(ctx: Context): String {
        val a = arr(ctx, "notes")
        if (a.length() == 0) return "No notes saved."
        return (0 until a.length()).joinToString("; ") { "${it + 1}. ${a.getString(it)}" }
    }

    // ---------- calculator ----------
    private fun calc(e: String): String = try {
        val v = Parser(e).parse()
        if (v.isNaN() || v.isInfinite()) "Cannot compute (invalid or division by zero)"
        else java.math.BigDecimal(v).round(java.math.MathContext(12)).stripTrailingZeros().toPlainString()
    } catch (ex: Exception) { "Cannot compute: ${ex.message}" }

    private class Parser(val s: String) {
        var p = 0
        fun parse(): Double { val v = expr(); skip(); if (p < s.length) throw Exception("unexpected '${s[p]}'"); return v }
        fun skip() { while (p < s.length && s[p].isWhitespace()) p++ }
        fun eat(c: Char): Boolean { skip(); if (p < s.length && s[p] == c) { p++; return true }; return false }
        fun expr(): Double { var v = term(); while (true) { v = if (eat('+')) v + term() else if (eat('-')) v - term() else return v } }
        fun term(): Double {
            var v = power()
            while (true) { v = if (eat('*') || eat('×')) v * power() else if (eat('/') || eat('÷')) v / power() else if (eat('%')) v % power() else return v }
        }
        fun power(): Double { val b = unary(); return if (eat('^')) b.pow(power()) else b }
        fun unary(): Double = if (eat('-')) -unary() else if (eat('+')) unary() else atom()
        fun atom(): Double {
            skip()
            if (eat('(')) { val v = expr(); if (!eat(')')) throw Exception("missing )"); return v }
            val st = p
            if (p < s.length && s[p].isLetter()) {
                while (p < s.length && s[p].isLetter()) p++
                val n = s.substring(st, p).lowercase(Locale.US)
                if (n == "pi") return Math.PI
                if (!eat('(')) throw Exception("bad expression")
                val v = expr(); if (!eat(')')) throw Exception("sqrt needs )")
                return when (n) { "sqrt" -> sqrt(v); "abs" -> Math.abs(v); "floor" -> floor(v); "round" -> Math.round(v).toDouble(); else -> throw Exception("bad expression") }
            }
            while (p < s.length && (s[p].isDigit() || s[p] == '.')) p++
            if (st == p) throw Exception("bad expression")
            return s.substring(st, p).toDouble()
        }
    }
}
