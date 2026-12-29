package com.pocketmind.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.*

private fun req(name: String, vararg args: Pair<String, Any?>) = ToolRequest(
    name,
    JsonObject(args.associate { (k, v) -> k to when (v) { is Number -> JsonPrimitive(v); is Boolean -> JsonPrimitive(v); else -> JsonPrimitive(v?.toString()) } }),
)

private class FakePhone : Phone {
    val calls = mutableListOf<String>()
    private fun log(s: String) = ToolResult.ok(s).also { calls += s }
    override fun setAlarm(hour: Int, minute: Int, label: String?) = log("alarm $hour:$minute $label")
    override fun startTimer(seconds: Int, label: String?) = log("timer $seconds")
    override fun setFlashlight(on: Boolean) = log("light $on")
    override fun deviceStatus() = log("status")
    override fun openApp(name: String): ToolResult = throw IllegalStateException("boom")
    override fun dismissAlarm(hour: Int, minute: Int) = log("dismiss $hour:$minute")
    override fun media(action: MediaAction) = log("media $action")
    override fun setVolume(percent: Int) = log("volume $percent")
    override fun setBrightness(percent: Int) = log("brightness $percent")
    override fun copy(text: String) = log("copy $text")
    override fun clipboard() = log("clipboard")
    override fun openSettings(page: String) = log("settings $page")
    override fun searchWeb(query: String) = log("web $query")
    var inbox: List<PhoneMessage>? = null
    override fun messages() = inbox
    override fun reply(messageId: Int, text: String) = log("reply $messageId $text")
    override suspend fun doInApps(goal: String) = log("apps $goal").copy(endsTurn = true)
    override fun addCalendarEvent(title: String, start: ZonedDateTime, minutes: Int) = log("event $title $start $minutes")
}

private class ScriptedModel(vararg replies: ModelReply) : ChatModel {
    private val queue = ArrayDeque(replies.toList())
    val inputs = mutableListOf<ModelInput>()
    override suspend fun send(input: ModelInput, onText: (String) -> Unit): ModelReply {
        inputs += input
        return (if (queue.size > 1) queue.removeFirst() else queue.first()).also { if (it.text.isNotEmpty()) onText(it.text) }
    }
}

class CoreTest {
    @get:Rule val dir = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2026-12-29T21:00:00Z"), ZoneId.of("UTC"))
    private val phone = FakePhone()
    private val notes by lazy { NoteStore(File(dir.root, "notes.json")) }
    private var guarded = true
    private var answer = Answer(true)
    private val asked = mutableListOf<Approval>()
    private val approver = Approver { asked += it; answer }
    private val tools by lazy { ToolRegistry(builtInTools(notes, phone, approver, { guarded }, true, clock), approver) { guarded } }

    // Calculator
    @Test fun arithmetic() {
        mapOf(
            "2+3*4" to "14", "(2+3)*4" to "20", "0.1+0.2" to "0.3", "10/4" to "2.5", "-2^2" to "-4", "2^-1" to "0.5",
            "2^3^2" to "512", "1,250 * 2" to "2500", "200 * 15%" to "30", "18% of 2,450" to "441", "sqrt(2)^2" to "2", "6 ÷ 3 =" to "2", "1/3" to "0.3333333333",
            "1/10^12" to "0.000000000001", "5 - -3" to "8",
        ).forEach { (e, want) -> assertEquals(e, want, Calculator.evaluate(e)) }
    }

    @Test fun badSumsAreRefused() = listOf("", "2+", "1/0", "abc", "(1", "2 3", "1.2.3", "9^99999", "sqrt(-1)").forEach {
        assertThrows(it, IllegalArgumentException::class.java) { Calculator.evaluate(it) }
    }

    // Notes
    @Test fun notesSurviveRestartAndIdsAreNotReused() {
        val f = File(dir.root, "n.json")
        NoteStore(f).apply { add("Wifi code is 1234"); add("Buy milk"); delete(2) }
        val again = NoteStore(f)
        assertEquals(listOf("Wifi code is 1234"), again.all().map { it.text })
        assertEquals(3, again.add("x").id)
    }

    @Test fun searchRanksByMatches() {
        notes.add("Buy milk"); notes.add("Sara likes oat milk"); notes.add("Car service")
        assertEquals("Sara likes oat milk", notes.search("what milk does Sara like").first().text)
        assertEquals(3, notes.search("my notes").size)
        assertTrue(notes.search("passport").isEmpty())
    }

    @Test fun damagedNotesFileIsKept() {
        val f = File(dir.root, "bad.json").apply { writeText("{oops") }
        assertTrue(NoteStore(f).all().isEmpty())
        assertEquals("{oops", File(f.path + ".damaged").readText())
    }

    // Tools
    @Test fun looseArgumentsAreAccepted() = runTest {
        assertTrue(tools.run(req("set_alarm", "hour" to "7", "minute" to 30.0)).ok)
        assertTrue(tools.run(req("flashlight", "on" to "on")).ok)
        assertTrue(tools.run(req("start_timer", "minutes" to 5)).ok)
        assertEquals(listOf("alarm 7:30 null", "light true", "timer 300"), phone.calls)
    }

    @Test fun badArgumentsBecomeErrorsTheModelCanRead() = runTest {
        listOf(
            req("set_alarm", "hour" to 25, "minute" to 0), req("set_alarm", "hour" to 7), req("start_timer"),
            req("nope"), req("open_app", "name" to "x"), req("days_until", "date" to "tomorrow"), req("calculate", "expression" to "1/0"),
            req("add_calendar_event", "title" to "a", "date" to "2027-01-01", "time" to "noon"),
        ).forEach { val r = tools.run(it); assertFalse("$it", r.ok); assertTrue(r.output.startsWith("Error")) }
        assertTrue(phone.calls.isEmpty())
    }

    @Test fun datesAndEvents() = runTest {
        assertEquals("Friday 1 January 2027 is in 3 days", tools.run(req("days_until", "date" to "2027-01-01")).output)
        tools.run(req("add_calendar_event", "title" to "Dentist", "date" to "2027-01-02", "time" to "9:15"))
        assertEquals("event Dentist 2027-01-02T09:15Z[UTC] 60", phone.calls.single())
    }

    @Test fun deletingNeedsApproval() = runTest {
        notes.add("keep me")
        answer = Answer(false)
        assertFalse(tools.run(req("delete_note", "id" to 1)).ok)
        assertEquals(1, notes.all().size)
        answer = Answer(true)
        assertTrue(tools.run(req("delete_note", "id" to 1)).ok)
        assertTrue(notes.all().isEmpty())
    }

    @Test fun withGuardrailsOffDeletingDoesNotAsk() = runTest {
        guarded = false
        notes.add("x")
        assertTrue(tools.run(req("delete_note", "id" to 1)).ok)
        assertTrue(asked.isEmpty())
    }

    @Test fun repliesAreAlwaysCheckedAndCanBeEdited() = runTest {
        phone.inbox = listOf(PhoneMessage(4, "WhatsApp", "Sara", "Coming tonight?", true), PhoneMessage(5, "Bank", "Bank", "Your verification code is 482913", false))
        guarded = false
        answer = Answer(false)
        tools.run(req("reply_to_message", "to" to "sara", "text" to "Yes!"))
        assertTrue(phone.calls.isEmpty())
        answer = Answer(true, "Yes, at 8")
        tools.run(req("reply_to_message", "to" to "sara", "text" to "Yes!"))
        assertEquals(listOf("reply 4 Yes, at 8"), phone.calls)
        assertFalse(tools.run(req("reply_to_message", "to" to "Bank", "text" to "hi")).ok)
        assertTrue("482913" in tools.run(req("read_messages")).output)
        guarded = true
        assertFalse("482913" in tools.run(req("read_messages")).output)
        phone.inbox = null
        assertFalse(tools.run(req("read_messages")).ok)
    }

    @Test fun appNames() {
        val apps = listOf("Camera", "Google Maps", "Maps Go", "WhatsApp", "Calculator")
        assertEquals("WhatsApp", bestAppMatch("whats app", apps))
        assertEquals("Camera", bestAppMatch("the camera".removePrefix("the "), apps))
        assertEquals("Maps Go", bestAppMatch("maps", apps))
        assertNull(bestAppMatch("Spotify", apps))
    }

    // Agent
    @Test fun runsToolThenAnswers() = runTest {
        val model = ScriptedModel(ModelReply("", listOf(req("calculate", "expression" to "12*12"))), ModelReply("It's 144.", emptyList()))
        val events = mutableListOf<AgentEvent>()
        assertEquals("It's 144.", Agent(model, tools).run("12 times 12?") { events += it })
        assertEquals("12*12 = 144", (model.inputs[1] as ModelInput.ToolResults).results.single().second.output)
        assertEquals(3, events.size)
    }

    @Test fun shortlistsToolsForSmallModels() {
        notes.add("The spare key is with Omar")
        fun names(t: String) = tools.shortlist(t).map { it.name }
        assertEquals(listOf("set_alarm"), names("Wake me up at 7:15"))
        assertEquals(listOf("calculate"), names("What is 18% of 2450?"))
        assertEquals(listOf("find_notes"), names("Who has the spare key?"))
        assertTrue("reply_to_message" in names("Reply to Sara that I'm late"))
        assertEquals(tools.tools.size, names("¿Qué tal?").size)
    }

    @Test fun readsToolCallsWrittenAsText() {
        val r = toolCallInText("""Sure: {"name": "set_volume", "arguments": {"percent": 20}}""", setOf("set_volume"))
        assertEquals("set_volume", r?.name)
        assertNull(toolCallInText("""{"name": "other"}""", setOf("set_volume")))
        assertNull(toolCallInText("no {json} here", setOf("set_volume")))
    }

    @Test fun smallModelsShowTheResultItself() = runTest {
        val model = ScriptedModel(ModelReply("", listOf(req("calculate", "expression" to "oops"))), ModelReply("", listOf(req("calculate", "expression" to "2+2"))))
        assertEquals("2+2 = 4", Agent(model, tools, answerWithResults = true).run("?") {})
    }

    @Test fun repeatedCallRunsOnceAndStops() = runTest {
        val model = ScriptedModel(ModelReply("", listOf(req("save_note", "text" to "milk"))))
        assertEquals("Saved: milk", Agent(model, tools).run("remember milk") {})
        assertEquals(1, notes.all().size)
    }

    @Test fun endlessToolCallsAreCutOff() = runTest {
        var n = 0
        val model = object : ChatModel {
            override suspend fun send(input: ModelInput, onText: (String) -> Unit) = ModelReply("", listOf(req("calculate", "expression" to "${n++}+1")))
        }
        assertTrue(Agent(model, tools, maxRounds = 4).run("go") {}.contains(Agent.TOO_MANY_STEPS))
        assertEquals(4, n)
    }

    @Test fun emptyReplyStillSaysSomething() = runTest {
        assertEquals(Agent.EMPTY_REPLY, Agent(ScriptedModel(ModelReply(" ", emptyList())), tools).run("hi") {})
    }

    // Recommendations
    private fun pick(ram: Int, ghz: Double?, freeGb: Int = 64, bits64: Boolean = true) =
        recommend(DeviceSpecs("t", ram, freeGb * 1_000_000_000L, ghz, bits64)).find { it.fit == Fit.RECOMMENDED }?.model?.id

    @Test fun picksByPhone() {
        assertEquals("lfm2.5-1.2b-light", pick(3, 1.8))
        assertEquals("lfm2.5-1.2b-light", pick(4, 2.0))
        assertEquals("lfm2.5-1.2b", pick(6, 2.2))
        assertEquals("lfm2.5-1.2b", pick(8, 2.2)) // plenty of memory but a slow chip
        assertEquals("gemma-4-e2b", pick(8, 3.0))
        assertEquals("gemma-4-e4b", pick(12, 3.3))
        assertEquals("gemma-4-e4b", pick(16, null))
        assertEquals("lfm2.5-1.2b-light", pick(12, 3.3, freeGb = 2)) // nearly full
        assertNull(pick(2, 1.5))
        assertNull(pick(8, 3.0, bits64 = false))
        assertNull(pick(12, 3.3, freeGb = 1))
    }

    @Test fun downloadedModelNeedsNoMoreStorage() {
        val d = DeviceSpecs("t", 12, 100, 3.3, true)
        assertEquals("gemma-4-e2b", recommend(d, downloaded = setOf("gemma-4-e2b")).single { it.fit == Fit.RECOMMENDED }.model.id)
    }

    @Test fun ramIsRoundedToTheSoldSize() {
        val g = 1024.0 * 1024 * 1024
        mapOf(3.6 to 4, 5.5 to 6, 7.3 to 8, 11.2 to 12, 15.1 to 16, 2.8 to 3).forEach { (r, want) -> assertEquals(want, advertisedRamGb((r * g).toLong())) }
    }
}
