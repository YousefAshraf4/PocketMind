package com.pocketmind.app.engine

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.tool
import com.pocketmind.core.Accelerator
import com.pocketmind.core.ChatModel
import com.pocketmind.core.ModelInput
import com.pocketmind.core.ModelReply
import com.pocketmind.core.StepPlanner
import com.pocketmind.core.Tool
import com.pocketmind.core.ToolRequest
import com.pocketmind.core.toolCallInText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class Turn(val fromUser: Boolean, val text: String)

/**
 * A model loaded with LiteRT-LM. Holds one conversation at a time, because each one takes a lot of
 * memory. This file has no Android code, so the model check on a computer uses it as it is.
 * Calls must not overlap.
 */
class LiteRtEngine(modelPath: String, accelerator: Accelerator, private val contextTokens: Int, cacheDir: String,
    /** Most tokens the model may think before each step in another app. 0 turns thinking off. */
    private val stepThinking: Int = 0,
) : AutoCloseable {
    private val engine = Engine(
        EngineConfig(
            modelPath = modelPath,
            backend = if (accelerator == Accelerator.GPU) Backend.GPU() else Backend.CPU(),
            maxNumTokens = contextTokens,
            cacheDir = cacheDir,
        ),
    ).also {
        try {
            it.initialize()
        } catch (e: Throwable) {
            runCatching { it.close() }
            throw e
        }
    }
    private var current: Conversation? = null
    private var toolNames = emptySet<String>()

    /** The chat that [current] belongs to, or null when a planner step used it last. */
    private var owner: Chat? = null

    private fun open(system: String, tools: List<Tool>, history: List<Turn>, temperature: Double, think: Int = 0): Conversation {
        current?.close()
        current = null
        owner = null
        toolNames = tools.map { it.name }.toSet()
        return engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                initialMessages = history.map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) },
                tools = tools.map { t ->
                    tool(object : OpenApiTool {
                        override fun getToolDescriptionJsonString() = t.schema().toString()
                        override fun execute(paramsJsonString: String) = error("tools run in Agent")
                    })
                },
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = temperature),
                automaticToolCalling = false,
                thinkingConfig = ThinkingConfig(enableThinking = think > 0, thinkingTokenBudget = if (think > 0) think else -1),
                extraContext = mapOf("enable_thinking" to (think > 0)),
                maxOutputToken = MAX_REPLY_TOKENS,
            ),
        ).also { current = it }
    }

    /** A chat that remembers. It starts over from its recent turns when the model's memory fills up. */
    inner class Chat(
        private val system: () -> String,
        private val tools: (String) -> List<Tool>,
        history: List<Turn>,
        /** Start every message fresh and put the chat so far in the instructions. */
        private val recap: Boolean = false,
    ) : ChatModel {
        private val turns = history.toMutableList()

        /** Call when a turn is over, with what the user saw. */
        fun remember(user: String, reply: String) {
            turns += Turn(true, user)
            turns += Turn(false, reply)
        }

        /** Call when a turn was stopped halfway, so the next one starts clean. */
        fun reset() { if (owner === this) owner = null }

        override suspend fun send(input: ModelInput, onText: (String) -> Unit): ModelReply = withContext(Dispatchers.IO) {
            val conversation = current.takeIf { owner === this@Chat }
            val message = when (input) {
                is ModelInput.User -> Message.user(input.text)
                is ModelInput.ToolResults -> Message.tool(Contents.of(input.results.map { (r, out) -> Content.ToolResponse(r.name, out.output) }))
            }
            val full = conversation != null && conversation.getTokenCount() > contextTokens * 6 / 10
            val ready = if (conversation == null || ((full || recap) && input is ModelInput.User)) {
                val past = recent()
                val instructions = if (recap && past.isNotEmpty()) {
                    system() + "\n\nEarlier in this chat:\n" + past.takeLast(6).joinToString("\n") { "${if (it.fromUser) "User" else "You"}: ${it.text.take(300)}" }
                } else system()
                open(instructions, tools((input as? ModelInput.User)?.text.orEmpty()), if (recap) emptyList() else past, temperature = 0.2).also { owner = this@Chat }
            } else conversation
            stream(ready, message, onText)
        }

        private fun recent(): List<Turn> {
            var budget = contextTokens // characters, so about a quarter of the memory
            return turns.takeLast(12).map { it.copy(text = it.text.take(1500)) }.asReversed()
                .takeWhile { budget -= it.text.length; budget > 0 }.asReversed()
                .dropWhile { !it.fromUser }
        }
    }

    val planner = StepPlanner { system, prompt, tools ->
        withContext(Dispatchers.IO) { stream(open(system, tools, emptyList(), temperature = 0.1, think = stepThinking), Message.user(prompt)) {} }
    }

    private suspend fun stream(conversation: Conversation, message: Message, onText: (String) -> Unit): ModelReply {
        val text = StringBuilder()
        val calls = mutableListOf<ToolRequest>()
        var finish: String? = null
        val done = CompletableDeferred<Unit>()
        conversation.sendMessageStream(message, object : MessageCallback {
            override fun onMessage(message: Message) {
                message.finishReason?.let { finish = it }
                message.toolCalls.forEach { calls += ToolRequest(it.name, it.arguments.toJson()) }
                val piece = message.contents.toString()
                if (piece.isNotEmpty()) {
                    text.append(piece)
                    clean(text.toString()).takeIf { it.isNotEmpty() }?.let(onText)
                }
            }
            override fun onDone() { done.complete(Unit) }
            override fun onError(throwable: Throwable) { done.completeExceptionally(throwable) }
        })
        try {
            done.await()
        } finally {
            if (!done.isCompleted) withContext(NonCancellable) {
                // Stopped by the user. The model has to be idle before it can be used again.
                conversation.cancelProcess()
                withTimeoutOrNull(15_000) { runCatching { done.await() } }
            }
        }
        val answer = clean(text.toString())
        if (calls.isEmpty()) toolCallInText(answer, toolNames)?.let { return ModelReply("", listOf(it)) }
        return ModelReply(answer, calls, truncated = finish == "max_tokens")
    }

    override fun close() {
        current?.close()
        current = null
        engine.close()
    }

    companion object {
        private const val MAX_REPLY_TOKENS = 1024
        private val THINKING = Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL)
        private fun clean(text: String) = text.replace(THINKING, "").trimStart()

        private fun Map<*, *>.toJson(): JsonObject = JsonObject(entries.associate { (k, v) -> k.toString() to v.toElement() })
        private fun Any?.toElement(): JsonElement = when (this) {
            null -> JsonNull
            is Number -> JsonPrimitive(this)
            is Boolean -> JsonPrimitive(this)
            is Map<*, *> -> toJson()
            is List<*> -> JsonArray(map { it.toElement() })
            else -> JsonPrimitive(toString())
        }
    }
}
