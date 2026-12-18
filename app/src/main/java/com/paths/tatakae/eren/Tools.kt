package com.paths.tatakae.eren

import com.paths.tatakae.data.*
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.util.UUID

/** [line] is shown in the chat when something changed. A failed call leaves [state] as it was. */
class ToolResult(val state: AppState, val reply: String, val line: String? = null) {
    val failed get() = line == null
}

/**
 * Everything Claude may change. Nothing here can start a TikTok session, loosen a limit, end Strict Mode or delete.
 * Inputs are checked by hand because the model's arguments arrive unvalidated.
 */
object Tools {
    const val PAUSED_LINE = "Everything paused"

    private class Bad(message: String) : Exception(message)

    fun run(s: AppState, name: String, input: JsonObject, now: Long, newId: () -> String = { UUID.randomUUID().toString().take(13) }): ToolResult =
        try {
            when (name) {
                "add_task" -> addTask(s, Args(input, "title", "day", "start", "minutes", "goal_id"), newId())
                "complete_task" -> completeTask(s, Args(input, "task_id"), now)
                "reschedule_task" -> reschedule(s, Args(input, "task_id", "day", "start", "minutes"))
                "add_goal" -> addGoal(s, Args(input, "title", "why"), newId())
                "complete_habit" -> completeHabit(s, Args(input, "habit_id"))
                "pause_all" -> pauseAll(s, Args(input))
                "start_focus" -> startFocus(s, Args(input, "minutes"), now)
                else -> throw Bad("There is no tool called $name.")
            }
        } catch (e: Bad) {
            ToolResult(s, "Error: ${e.message}")
        }

    private fun addTask(s: AppState, a: Args, id: String): ToolResult {
        val title = a.text("title", 120) ?: throw Bad("title is required.")
        val day = a.day(s) ?: s.day
        val start = a.start()
        val minutes = a.int("minutes", 5..240) ?: 30
        val goal = a.text("goal_id", 200)?.let { key -> s.goals.byId(key) { it.id } ?: throw Bad("No goal has that goal_id.") }
        val sameDay = if (day == s.day) s.tasksToday else s.tasks.filter { it.day == day }
        if (sameDay.any { !it.done && it.title.equals(title, true) }) throw Bad("An open task with that title already exists that day.")
        if (sameDay.count { !it.done } >= 30) throw Bad("That day already holds 30 open tasks.")
        val task = Task(id, title, day, goal?.id, start, minutes, source = "eren")
        return ToolResult(Rules.saveTask(s, task), "Added with task_id $id for $day.", "Added \"$title\"${at(day, start, s)}, ${minutes}m")
    }

    private fun completeTask(s: AppState, a: Args, now: Long): ToolResult {
        val task = task(s, a)
        if (task.done) throw Bad("That task is already done.")
        return ToolResult(Rules.toggleTask(s, task.id, now), "Marked done.", "Done: \"${Snapshot.clean(task.title)}\"")
    }

    private fun reschedule(s: AppState, a: Args): ToolResult {
        val task = task(s, a)
        if (task.done) throw Bad("That task is already done.")
        val day = a.day(s)
        val clear = a.raw("start") == "none"
        val start = if (clear) null else a.start()
        val minutes = a.int("minutes", 5..240)
        if (day == null && start == null && !clear && minutes == null) throw Bad("Give a new day, start or minutes.")
        val moved = task.copy(
            day = day ?: maxOf(task.day, s.day),
            start = if (clear) null else start ?: task.start,
            minutes = minutes ?: task.minutes,
        )
        if (moved == task) throw Bad("The task is already set that way.")
        return ToolResult(
            Rules.saveTask(s, moved), "Moved to ${moved.day}${moved.start?.let { " ${clock(it)}" }.orEmpty()}, ${moved.minutes}m.",
            "Moved \"${Snapshot.clean(task.title)}\"${at(moved.day, moved.start, s)}, ${moved.minutes}m",
        )
    }

    private fun addGoal(s: AppState, a: Args, id: String): ToolResult {
        val title = a.text("title", 120) ?: throw Bad("title is required.")
        val why = a.text("why", 300).orEmpty()
        if (s.goals.any { it.title.equals(title, true) }) throw Bad("That goal already exists.")
        if (s.goals.size >= 20) throw Bad("There are already 20 goals.")
        return ToolResult(Rules.saveGoal(s, Goal(id, title, why, "eren")), "Added with goal_id $id.", "Added goal \"$title\"")
    }

    private fun completeHabit(s: AppState, a: Args): ToolResult {
        val key = a.text("habit_id", 200) ?: throw Bad("habit_id is required.")
        val habit = s.habits.byId(key) { it.id } ?: throw Bad("No habit has that habit_id.")
        if (habit.id in s.doneIds) throw Bad("That habit is already done today.")
        if (habit !in s.dueToday) throw Bad("That habit is not due today. The user can check it off on the Habits screen.")
        return ToolResult(Rules.toggleHabit(s, habit.id), "Marked done.", "Habit kept: \"${Snapshot.clean(habit.title)}\"")
    }

    private fun pauseAll(s: AppState, a: Args): ToolResult {
        if (s.paused) throw Bad("Everything is already paused.")
        return ToolResult(Rules.pause(s), "Everything is paused.", PAUSED_LINE)
    }

    private fun startFocus(s: AppState, a: Args, now: Long): ToolResult {
        val minutes = a.int("minutes", 10..180) ?: throw Bad("minutes is required.")
        if (!s.focus.idle) throw Bad("A focus block is already ${if (s.focus.running) "running" else "paused"}. The user controls it on the Focus screen.")
        val state = s.copy(focus = FocusTimer(minutes, endsAt = now + minutes * 60_000L))
        return ToolResult(state, "Focus block started.", "Focus block started, ${minutes}m")
    }

    private fun task(s: AppState, a: Args): Task {
        val key = a.text("task_id", 200) ?: throw Bad("task_id is required.")
        return s.tasks.byId(key) { it.id } ?: throw Bad("No task has that task_id.")
    }

    /** Ids are shown to the model cleaned, so they are matched the same way. */
    private fun <T> List<T>.byId(key: String, id: (T) -> String) = firstOrNull { Snapshot.clean(id(it)) == Snapshot.clean(key) }

    private fun at(day: String, start: Int?, s: AppState) =
        (if (day == s.day) " today" else " on $day") + start?.let { " at ${clock(it)}" }.orEmpty()

    private class Args(private val input: JsonObject, vararg known: String) {
        init {
            (input.keys - known.toSet()).firstOrNull()?.let { throw Bad("Unknown field ${it.take(40)}.") }
        }

        private fun value(key: String) = input[key]?.takeIf { it !is JsonNull }

        fun raw(key: String): String? = value(key)?.let { v ->
            (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw Bad("$key must be a string.")
        }

        fun text(key: String, max: Int): String? {
            val text = Snapshot.clean(raw(key) ?: return null, Int.MAX_VALUE)
            if (text.isEmpty()) throw Bad("$key is empty.")
            if (text.length > max) throw Bad("$key is longer than $max characters.")
            return text
        }

        fun int(key: String, range: IntRange): Int? {
            val n = (value(key) ?: return null).let { v -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull }
                ?: throw Bad("$key must be a whole number.")
            return n.takeIf { it in range } ?: throw Bad("$key must be from ${range.first} to ${range.last}.")
        }

        fun day(s: AppState): String? {
            val day = raw("day") ?: return null
            val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: throw Bad("day must look like 2026-01-31.")
            if (date < s.date || date > s.date.plusDays(60)) throw Bad("day must be from today to 60 days ahead.")
            return date.toString()
        }

        fun start(): Int? {
            val start = raw("start") ?: return null
            val (h, m) = Regex("([01]\\d|2[0-3]):([0-5]\\d)").matchEntire(start)?.destructured ?: throw Bad("start must be 24 hour HH:MM.")
            return h.toInt() * 60 + m.toInt()
        }
    }

    val definitions: JsonArray = buildJsonArray {
        val day = "Date as YYYY-MM-DD, from today to 60 days ahead."
        val start = "Start time, 24 hour HH:MM."
        add(
            tool(
                "add_task", "Add a task to the user's plan. Use only after the user asked for it or agreed to it. Check the data first so you do not add a copy.",
                listOf("title"),
                "title" to text("Short task title, up to 120 characters."),
                "day" to text("$day Leave out for today."),
                "start" to text("$start Leave out if it has no fixed time."),
                "minutes" to number("Length in minutes, 5 to 240. Default 30."),
                "goal_id" to text("Id of an existing goal this serves."),
            )
        )
        add(tool("complete_task", "Mark a task done. Only when the user says they finished it.", listOf("task_id"), "task_id" to text("Id from the data.")))
        add(
            tool(
                "reschedule_task", "Move an open task or change its time or length. Give at least one of day, start or minutes.", listOf("task_id"),
                "task_id" to text("Id from the data."),
                "day" to text(day),
                "start" to text("$start Use \"none\" to remove the fixed time."),
                "minutes" to number("New length in minutes, 5 to 240."),
            )
        )
        add(
            tool(
                "add_goal", "Add a long-term goal. Only when the user states it as one.", listOf("title"),
                "title" to text("Short goal, up to 120 characters."), "why" to text("Why it matters, in the user's words."),
            )
        )
        add(
            tool(
                "complete_habit", "Mark a habit due today as done. Only when the user says they have already done it. This can unlock a TikTok session, so never do it on a promise.",
                listOf("habit_id"), "habit_id" to text("Id from the data."),
            )
        )
        add(tool("pause_all", "Stop all blocking, reminders and timers until the user resumes. Use when the user says they feel really bad or asks for everything to stop.", emptyList()))
        add(tool("start_focus", "Start the focus timer now. Only when the user wants to begin.", listOf("minutes"), "minutes" to number("Length in minutes, 10 to 180.")))
    }

    private fun text(description: String) = buildJsonObject { put("type", "string"); put("description", description) }
    private fun number(description: String) = buildJsonObject { put("type", "integer"); put("description", description) }

    private fun tool(name: String, description: String, required: List<String>, vararg fields: Pair<String, JsonObject>) = buildJsonObject {
        put("name", name)
        put("description", description)
        put("eager_input_streaming", true)
        putJsonObject("input_schema") {
            put("type", "object")
            putJsonObject("properties") { fields.forEach { (k, v) -> put(k, v) } }
            putJsonArray("required") { required.forEach { add(it) } }
            put("additionalProperties", false)
        }
    }
}
