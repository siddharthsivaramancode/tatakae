package com.paths.tatakae

import com.paths.tatakae.data.AppState
import com.paths.tatakae.data.Rules
import com.paths.tatakae.service.SyncImport
import com.paths.tatakae.service.SyncParser
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class SyncTest {
    private val now = 1_800_000_000_000L
    private fun parse(text: String) = SyncParser.parse(text, now)

    @Test fun readsWhatThePcWrites() {
        val plan = parse(
            """{"generatedAt":$now,"goals":[{"id":"g","title":"Ship it","why":"Soon"}],
            "tasks":[{"id":"t","title":"Write it","goalId":"g","minutes":45},{"id":"u","title":"Send it","goalId":null,"minutes":10}],
            "context":"You are building."}"""
        )!!
        assertEquals("Soon", plan.goals.single().why)
        assertEquals(listOf("g", null), plan.tasks.map { it.goalId })
        assertEquals(45, plan.tasks[0].minutes)
        assertEquals("You are building.", plan.context)

        val s = Rules.applySync(AppState().rolledTo(LocalDate.of(2026, 12, 14)), plan)
        assertEquals("claude", s.goals.single().source)
        assertEquals(s, Rules.applySync(s, plan))
    }

    @Test fun badItemsAreDroppedAlone() {
        val plan = parse(
            """{"generatedAt":$now,"extra":1,"goals":"none","tasks":[7,null,{"id":"a"},{"title":"No id"},{"id":5,"title":"Number id"},
            {"id":"b","title":"  Line\n one  ","minutes":"x"},{"id":"b","title":"Twice"},{"id":"c","title":"Long","minutes":9000},{"id":"d","title":"   "}]}"""
        )!!
        assertEquals(listOf("b", "c"), plan.tasks.map { it.id })
        assertEquals("Line one", plan.tasks[0].title)
        assertEquals(listOf(30, 120), plan.tasks.map { it.minutes })
        assertTrue(plan.goals.isEmpty())
    }

    @Test fun limitsHold() {
        fun many(n: Int) = (1..n).joinToString(",", "[", "]") { """{"id":"i$it","title":"${"x".repeat(500)}"}""" }
        val plan = parse("""{"generatedAt":1,"goals":${many(20)},"tasks":${many(20)},"context":"${"y".repeat(5000)}"}""")!!
        assertEquals(SyncParser.MAX_GOALS, plan.goals.size)
        assertEquals(SyncParser.MAX_TASKS, plan.tasks.size)
        assertTrue(plan.tasks.all { it.title.length == 80 })
        assertEquals(600, plan.context.length)
        assertTrue(parse("""{"generatedAt":1,"tasks":[{"id":"${"i".repeat(65)}","title":"Long id"}]}""")!!.tasks.isEmpty())
    }

    @Test fun unusableFilesAreRefused() {
        listOf("", "{", "[]", "null", "{}", """{"generatedAt":"soon"}""", """{"generatedAt":-1}""", """{"generatedAt":${now * 2}}""")
            .forEach { assertNull(it, parse(it)) }
    }

    @Test fun oversizedFilesAreNotRead() {
        val file = File.createTempFile("sync", ".json")
        try {
            file.writeText("x".repeat(SyncParser.MAX_BYTES))
            assertEquals(SyncParser.MAX_BYTES, SyncImport.read(file)?.length)
            file.appendText("x")
            assertNull(SyncImport.read(file))
        } finally {
            file.delete()
        }
    }
}
