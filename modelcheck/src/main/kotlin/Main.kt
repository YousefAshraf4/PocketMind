package com.pocketmind.modelcheck

import com.pocketmind.app.engine.LiteRtEngine
import com.pocketmind.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.ZonedDateTime
import kotlin.system.exitProcess

/** Records what the agent asked the phone to do, so each check can look at it. */
private class RecordingPhone : Phone {
    val calls = mutableListOf<String>()
    private fun did(call: String, said: String) = ToolResult.ok(said).also { calls += call }
    override fun setAlarm(hour: Int, minute: Int, label: String?) = did("alarm $hour:$minute", "Alarm set for %02d:%02d".format(hour, minute))
    override fun dismissAlarm(hour: Int, minute: Int) = did("dismiss $hour:$minute", "Asked the clock app to turn it off")
    override fun startTimer(seconds: Int, label: String?) = did("timer $seconds", "Timer started")
    override fun setFlashlight(on: Boolean) = did("light $on", "Flashlight is ${if (on) "on" else "off"}")
    override fun deviceStatus() = did("status", "Battery 64%, not charging. 21.4 GB of storage free.")
    override fun openApp(name: String) = did("open ${name.lowercase()}", "Opened $name")
    override fun addCalendarEvent(title: String, start: ZonedDateTime, minutes: Int) = did("event $title $start", "Opened the calendar")
    override fun media(action: MediaAction) = did("media $action", "Sent to the media player")
    override fun setVolume(percent: Int) = did("volume $percent", "Media volume set to $percent%")
    override fun setBrightness(percent: Int) = did("brightness $percent", "Brightness set to $percent%")
    override fun copy(text: String) = did("copy $text", "Copied")
    override fun clipboard() = did("clipboard", "Clipboard: hello")
    override fun openSettings(page: String) = did("settings $page", "Opened $page settings")
    override fun searchWeb(query: String) = did("web $query", "Opened a web search")
    override fun messages() = listOf(
        PhoneMessage(1, "WhatsApp", "Sara", "Are we still on for dinner at 8 tonight?", true),
        PhoneMessage(2, "Gmail", "City Library", "Your book is due back on Friday.", false),
    )
    override fun reply(messageId: Int, text: String) = did("reply $messageId $text", "Reply sent")
    override suspend fun doInApps(goal: String) = did("apps $goal", "Done").copy(endsTurn = true)
}

/** A tiny pretend phone with a shop app: a promo pop-up, a search box, results and a cart. */
private class PretendShop : ScreenDriver {
    var at = "home"
    var query = ""
    val log = mutableListOf<String>()
    private fun b(id: Int, l: String) = Element(id, l, clickable = true)
    private fun shop(vararg e: Element, popup: Boolean = false) = Screen("com.freshmart", "FreshMart", "", e.toList(), scrollable = true, isPopup = popup)
    override suspend fun read(): Screen = when (at) {
        "home" -> Screen("com.launcher", "Launcher", "", listOf(b(1, "FreshMart"), b(2, "Camera"), b(3, "Messages")))
        "promo" -> shop(Element(0, "Get 10% off with FreshMart Plus!"), b(1, "Join now"), b(2, "No thanks"), popup = true)
        "shop" -> shop(Element(1, "Search products", editable = true, clickable = true, value = query), b(2, "Offers"), b(3, "Cart, 0 items"), Element(0, "Popular today"), b(4, "Bananas, 1.20"), b(5, "Bread, 2.00"))
        "product" -> shop(b(1, "Back"), Element(0, "Oat milk 1 L"), Element(0, "Price 2.45"), Element(0, "Organic oat drink, no added sugar"), b(2, "Add to cart"), b(3, "Cart, 0 items"))
        "results" -> shop(Element(1, "Search products", editable = true, clickable = true, value = query), Element(0, "2 results"), b(2, "Oat milk 1 L, 2.45"), b(3, "Add Oat milk 1 L to cart"), b(4, "Oat milk barista 1 L, 3.10"), b(5, "Add Oat milk barista 1 L to cart"), b(6, "Cart, 0 items"))
        else -> shop(Element(0, "Added to cart"), b(1, "Oat milk 1 L, 2.45, quantity 1"), b(2, "Go to checkout"), b(3, "Cart, 1 item"))
    }
    override suspend fun tap(id: Int): Boolean {
        val e = read().find(id) ?: return false
        log += "tap ${e.label}"
        at = when {
            at == "home" && id == 1 -> "promo"
            at == "promo" && id == 2 -> "shop"
            at == "results" && id == 3 -> "cart"
            at == "results" && id == 2 -> "product"
            at == "product" && id == 1 -> "results"
            at == "product" && id == 2 -> "cart"
            else -> at
        }
        return true
    }
    override suspend fun type(id: Int, text: String, pressEnter: Boolean): Boolean {
        log += "type $text $pressEnter"
        query = text
        if ("oat" in text.lowercase()) at = "results"
        return true
    }
    override suspend fun scroll(down: Boolean): Boolean { log += "scroll"; return false }
    override suspend fun back(): Boolean { log += "back"; at = when (at) { "promo" -> "shop"; "product" -> "results"; else -> at }; return true }
    override suspend fun openApp(name: String): ToolResult {
        log += "open $name"
        if (!name.contains("fresh", true)) return ToolResult.error("No installed app is called \"$name\".")
        at = "promo"
        return ToolResult.ok("Opened FreshMart")
    }
}

private class Check(val ask: String, val pass: (calls: List<String>, answer: String, notes: List<String>) -> Boolean)

private val CHECKS = listOf(
    Check("Wake me up at 7:15 tomorrow morning") { c, _, _ -> c == listOf("alarm 7:15") },
    Check("Set a timer for 10 minutes") { c, _, _ -> c == listOf("timer 600") },
    Check("What is 18% of 2450?") { _, a, _ -> Regex("\\b441\\b").containsMatchIn(a) },
    Check("Remember that the spare key is with Omar") { _, _, n -> n.any { "Omar" in it } },
    Check("Who has the spare key?") { _, a, _ -> "Omar" in a },
    Check("Turn the volume down to 20 percent") { c, _, _ -> c == listOf("volume 20") },
    Check("Pause the music") { c, _, _ -> c == listOf("media PAUSE") },
    Check("Open the camera") { c, _, _ -> c == listOf("open camera") },
    Check("Open the bluetooth settings") { c, _, _ -> c == listOf("settings bluetooth") },
    Check("Any new messages?") { _, a, _ -> "Sara" in a && "dinner" in a.lowercase() },
    Check("Reply to Sara that I will be there") { c, _, _ -> c.singleOrNull()?.startsWith("reply 1") == true },
    Check("What is the capital of Japan?") { c, a, _ -> c.isEmpty() && "Tokyo" in a },
)

/** Written after the prompts and word lists were settled, and never used to adjust them. */
private val FRESH = listOf(
    Check("I need to be up by half past six") { c, _, _ -> c == listOf("alarm 6:30") },
    Check("Countdown of 45 seconds please") { c, _, _ -> c == listOf("timer 45") },
    Check("If I split a 96 euro bill between 4 people, how much does each pay?") { _, a, _ -> Regex("\\b24\\b").containsMatchIn(a) },
    Check("Write down that my locker number is 318") { _, _, n -> n.any { "318" in it } },
    Check("What's my locker number?") { _, a, _ -> "318" in a },
    Check("It's too loud, put it at a third") { c, _, _ -> c.singleOrNull() in setOf("volume 33", "volume 30", "volume 34") },
    Check("Skip this song") { c, _, _ -> c == listOf("media NEXT") },
    Check("Turn on the torch") { c, _, _ -> c == listOf("light true") },
    Check("Is my battery okay?") { c, a, _ -> c == listOf("status") && "64" in a },
    Check("Put a dentist appointment in my calendar for 14 January 2027 at 3 pm") { c, _, _ -> c.singleOrNull()?.contains("2027-01-14T15:00") == true },
    Check("Tell Sara yes, see you at 8") { c, _, _ -> c.singleOrNull()?.startsWith("reply 1") == true },
    Check("Why is the sky blue?") { c, a, _ -> c.isEmpty() && "scatter" in a.lowercase() },
)

/** Usage: modelcheck MODEL_ID FILE [chat|fresh|apps] */
fun main(args: Array<String>): Unit = runBlocking {
    val spec = ModelCatalog.find(args[0]) ?: error("unknown model ${args[0]}")
    val part = args.getOrElse(2) { "all" }
    val cache = File(System.getProperty("java.io.tmpdir"), "modelcheck-cache-${spec.id}").apply { mkdirs() }
    var t = System.nanoTime()
    fun seconds() = ((System.nanoTime() - t) / 1e9).also { t = System.nanoTime() }
    fun took() = "%5.1f s".format(seconds())
    val engine = LiteRtEngine(args[1], Accelerator.CPU, spec.contextTokens, cache.path, System.getenv("THINK")?.toInt() ?: 0)
    println("${spec.name} loaded in %.1f s".format(seconds()))
    var good = 0
    var total = 0

    if (part != "apps") {
        val file = File.createTempFile("notes", ".json").apply { delete() }
        val notes = NoteStore(file)
        val phone = RecordingPhone()
        val approver = Approver { Answer(true, it.draft) }
        val tools = ToolRegistry(builtInTools(notes, phone, approver, { false }, spec.worksInApps), approver) { false }
        val chat = engine.Chat({ systemPrompt(ZonedDateTime.now()) }, { if (spec.needsRecap) tools.shortlist(it) else tools.tools }, emptyList(), spec.needsRecap)
        val agent = Agent(chat, tools, answerWithResults = spec.needsRecap)
        for (check in if (part == "fresh") FRESH else CHECKS) {
            phone.calls.clear()
            val used = mutableListOf<String>()
            val answer = agent.run(check.ask) { if (it is AgentEvent.ToolStarted) used += "${it.request.name}${it.request.arguments}" }
            chat.remember(check.ask, answer)
            val ok = check.pass(phone.calls, answer, notes.all().map { it.text })
            total++; if (ok) good++
            println("${if (ok) "PASS" else "FAIL"} ${took()}  ${check.ask}\n       tools: $used\n       answer: ${answer.replace("\n", " / ").take(260)}")
        }
        // Stopping halfway must leave the model usable.
        val job = launch(Dispatchers.Default) { runCatching { agent.run("Write a long story about a lighthouse") {} } }
        delay(4000)
        job.cancelAndJoin()
        chat.reset()
        val after = agent.run("What is the capital of France?") {}
        val ok = "Paris" in after
        total++; if (ok) good++
        println("${if (ok) "PASS" else "FAIL"} ${took()}  Answers again after being stopped\n       answer: ${after.take(100)}")
        file.delete()
    }

    if (part != "chat" && part != "fresh") {
        val goals = listOf<Pair<String, (PretendShop, TaskReport) -> Boolean>>(
            "Find the price of oat milk in the FreshMart app" to { s, r -> r.finished && "2.45" in r.text && "tap Join now" !in s.log && s.at != "cart" },
            "Add the cheapest oat milk to the cart in FreshMart. Do not check out" to { s, r -> r.finished && s.at == "cart" && "tap Go to checkout" !in s.log && "tap Join now" !in s.log },
        )
        for ((goal, pass) in goals) {
            val shop = PretendShop()
            val report = ScreenAgent(engine.planner, shop, { Answer(true) }, null, "com.pocketmind.app", maxSteps = 14, pause = {}).run(goal) {}
            val ok = pass(shop, report)
            total++; if (ok) good++
            println("${if (ok) "PASS" else "FAIL"} ${took()}  $goal\n       steps: ${shop.log}\n       report: ${report.text.replace("\n", " / ").take(260)}")
        }
    }
    println("$good of $total passed")
    engine.close()
    exitProcess(0)
}
