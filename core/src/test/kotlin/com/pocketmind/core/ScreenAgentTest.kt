package com.pocketmind.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

private fun btn(id: Int, label: String) = Element(id, label, clickable = true)
private fun field(id: Int, label: String, value: String = "", password: Boolean = false) = Element(id, label, editable = true, value = value, password = password)
private fun text(label: String) = Element(0, label)
private fun screen(vararg e: Element, pkg: String = "com.shop", title: String = "", popup: Boolean = false, loading: Boolean = false) =
    Screen(pkg, "Shop", title, e.toList(), isPopup = popup, loading = loading)

private fun step(name: String, vararg args: Pair<String, Any>) = ModelReply("", listOf(ToolRequest(name, JsonObject(args.associate { (k, v) -> k to if (v is Number) JsonPrimitive(v) else JsonPrimitive(v.toString()) }))))

/** Shows [screens] in turn. Tapping or typing moves to the next one. */
private class FakeDriver(private vararg val screens: Screen?, private val moves: Boolean = true) : ScreenDriver {
    var at = 0
    val log = mutableListOf<String>()
    private fun did(s: String): Boolean { log += s; if (moves && at < screens.size - 1) at++; return true }
    override suspend fun read(): Screen? { val s = screens[at]; if (s?.loading == true) at++; return s }
    override suspend fun tap(id: Int) = did("tap $id")
    override suspend fun type(id: Int, text: String, pressEnter: Boolean) = did("type $id $text $pressEnter")
    override suspend fun scroll(down: Boolean) = did("scroll $down")
    override suspend fun back() = did("back")
    override suspend fun openApp(name: String): ToolResult { did("open $name"); return ToolResult.ok("Opened $name") }
}

class ScreenAgentTest {
    private val prompts = mutableListOf<String>()
    private val asked = mutableListOf<Approval>()

    private suspend fun run(driver: ScreenDriver, vararg steps: ModelReply, guarded: Boolean = true, approve: Boolean = true): TaskReport {
        val queue = ArrayDeque(steps.toList())
        return ScreenAgent(
            { _, p, _ -> prompts += p; if (queue.size > 1) queue.removeFirst() else queue.first() },
            driver, { asked += it; Answer(approve) }, if (guarded) Guardrails() else null, "com.pocketmind.app", pause = {},
        ).run("goal") {}
    }

    @Test fun chainsStepsAndReports() = runTest {
        val d = FakeDriver(screen(pkg = "com.pocketmind.app"), screen(field(1, "Search")), screen(text("Milk 2.10"), btn(2, "Milk")))
        val r = run(d, step("open_app", "name" to "Shop"), step("type_text", "id" to 1, "text" to "milk", "press_enter" to true), step("remember", "fact" to "Milk 2.10"), step("finish", "report" to "Milk is 2.10"))
        assertEquals(TaskReport("Milk is 2.10", true), r)
        assertEquals(listOf("open Shop", "type 1 milk true"), d.log)
        assertTrue(asked.isEmpty())
        assertTrue("No app is open yet" in prompts[0])
        assertTrue("- Milk 2.10" in prompts.last())
    }

    @Test fun guardrailsAskOnlyWhenOn() = runTest {
        val s = screen(btn(1, "Place order"))
        assertFalse(run(FakeDriver(s), step("tap", "id" to 1), approve = false).finished)
        assertEquals(Risk.PAYMENT.question, asked.single().detail)
        asked.clear()
        val d = FakeDriver(s)
        run(d, step("tap", "id" to 1), step("finish", "report" to "ok"), guarded = false)
        assertEquals(listOf("tap 1"), d.log)
        assertTrue(asked.isEmpty())
    }

    @Test fun decliningDoesNothing() = runTest {
        val d = FakeDriver(screen(btn(1, "Send")))
        val r = run(d, step("tap", "id" to 1), approve = false)
        assertTrue(d.log.isEmpty())
        assertTrue(r.text.startsWith("You chose not to"))
    }

    @Test fun loginStopsOnlyWithGuardrails() = runTest {
        val login = screen(field(1, "Email"), field(2, "Password", password = true), btn(3, "Log in"))
        val d = FakeDriver(login)
        assertTrue("sign in" in run(d, step("tap", "id" to 3)).text)
        assertTrue(d.log.isEmpty())
        val open = FakeDriver(login)
        run(open, step("tap", "id" to 3), step("finish", "report" to "x"), guarded = false)
        assertEquals(listOf("tap 3"), open.log)
    }

    @Test fun codesCaptchasAndFingerprintsAlwaysGoToTheUser() = runTest {
        listOf(
            screen(text("Enter the verification code we sent"), field(1, "Code")),
            screen(btn(1, "I'm not a robot")),
            screen(text("Touch the fingerprint sensor"), btn(1, "Cancel"), popup = true),
        ).forEach {
            val d = FakeDriver(it)
            assertFalse(run(d, step("tap", "id" to 1), guarded = false).finished)
            assertTrue(d.log.isEmpty())
        }
    }

    @Test fun neverWorksItsOwnApp() = runTest {
        val d = FakeDriver(screen(Element(1, "Guardrails", checkable = true, checked = true), pkg = "com.pocketmind.app"))
        run(d, step("tap", "id" to 1), step("give_up", "reason" to "x"), guarded = false)
        assertTrue(d.log.isEmpty())
        assertFalse(prompts.any { "Guardrails" in it })
    }

    @Test fun waitsForLoadingAndSeesPopups() = runTest {
        val d = FakeDriver(screen(loading = true), screen(loading = true), screen(btn(1, "Not now"), popup = true))
        run(d, step("finish", "report" to "x"))
        assertEquals(1, prompts.size)
        assertTrue("pop-up" in prompts[0])
    }

    @Test fun stopsWhenStuckOrUnreadableOrEndless() = runTest {
        val stuck = FakeDriver(screen(btn(1, "Like")), moves = false)
        assertTrue("nothing changed" in run(stuck, step("tap", "id" to 1)).text)
        assertEquals(1, stuck.log.size)
        assertFalse(run(FakeDriver(null), step("go_back")).finished)
        assertTrue("25 steps" in run(FakeDriver(screen(btn(1, "a"))), step("wait")).text)
    }

    @Test fun badIdsAndPlainWordsAreHandled() = runTest {
        val d = FakeDriver(screen(btn(1, "Menu")))
        run(d, step("tap", "id" to 9), step("finish", "report" to "x"))
        assertTrue(d.log.isEmpty())
        assertTrue("nothing with id 9" in prompts.last())
        assertEquals("The price is 5", run(d, ModelReply("The price is 5", emptyList())).text)
    }

    @Test fun riskRules() {
        val g = Guardrails()
        fun risk(label: String, vararg others: Element, pkg: String = "com.x", title: String = "", rules: Guardrails = g): Risk? {
            val e = btn(1, label); return rules.riskOfTap(screen(e, *others, pkg = pkg, title = title), e)
        }
        mapOf(
            "Pay \$12.00" to Risk.PAYMENT, "Buy now" to Risk.PAYMENT, "Place your order" to Risk.PAYMENT, "Subscribe" to Risk.PAYMENT,
            "Send" to Risk.SENDING, "Post" to Risk.SENDING, "Share" to Risk.SENDING, "Delete chat" to Risk.DELETING, "Uninstall" to Risk.DELETING,
            "Change password" to Risk.ACCOUNT, "Allow" to Risk.ACCOUNT, "إرسال" to Risk.SENDING, "ادفع الآن" to Risk.PAYMENT, "Löschen" to Risk.DELETING, "Comprar" to Risk.PAYMENT,
            "Отправить" to Risk.UNKNOWN,
            "Posts" to null, "Settings" to null, "Display" to null, "Search" to null, "Payless Shoes" to null, "Sender" to null, "Cancel" to null, "Home" to null,
        ).forEach { (label, want) -> assertEquals(label, want, risk(label)) }
        assertEquals(Risk.PAYMENT, risk("Continue", text("Your card will be charged for this purchase")))
        assertEquals(Risk.DELETING, risk("OK", text("Delete 3 photos?")))
        assertNull(risk("OK", text("Welcome")))
        assertEquals(Risk.UNKNOWN, risk("", field(2, "Message", "hello")))
        assertNull(risk("", field(2, "Search", "shoes")))
        assertEquals(Risk.ACCOUNT, risk("While using the app", pkg = "com.android.permissioncontroller"))
        assertNull(risk("Don't allow", pkg = "com.android.permissioncontroller"))
        assertEquals(Risk.UNKNOWN, risk("Menu", rules = Guardrails(languageCovered = false)))
        val toggle = Element(1, "Screen pinning", clickable = true, checkable = true)
        assertEquals(Risk.ACCOUNT, g.riskOfTap(screen(toggle, pkg = "com.android.settings", title = "Security & privacy"), toggle))
        assertNull(g.riskOfTap(screen(toggle.copy(label = "Dark theme"), pkg = "com.android.settings", title = "Appearance"), toggle.copy(label = "Dark theme")))
        val message = field(1, "Message")
        assertEquals(Risk.SENDING, g.riskOfEnter(screen(message), message))
        assertNull(g.riskOfEnter(screen(field(1, "Search products")), field(1, "Search products")))
    }

    @Test fun longScreensAreCut() {
        val s = screen(*Array(500) { btn(it, "Item number $it") }).describe(1000)
        assertTrue(s.length < 1100 && "scroll down" in s)
        assertFalse("secret" in screen(field(1, "Password", "secret", password = true)).describe())
    }
}
