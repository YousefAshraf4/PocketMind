package com.pocketmind.core

import kotlinx.serialization.json.JsonObject

/** A request from the model to run one tool. */
data class ToolRequest(val name: String, val arguments: JsonObject)

/** What a tool gave back. [summary] is shown to the user, [output] goes to the model. */
data class ToolResult(
    val output: String,
    val summary: String,
    val ok: Boolean = true,
    /** True when [summary] already is the answer, so the model has nothing to add. */
    val endsTurn: Boolean = false,
) {
    companion object {
        fun ok(output: String, summary: String = output) = ToolResult(output, summary)
        fun error(message: String) = ToolResult("Error: $message", message, ok = false)
    }
}

data class ModelReply(val text: String, val toolRequests: List<ToolRequest>, val truncated: Boolean = false)

sealed interface ModelInput {
    data class User(val text: String) : ModelInput
    data class ToolResults(val results: List<Pair<ToolRequest, ToolResult>>) : ModelInput
}

/** A language model that keeps the conversation so far. */
interface ChatModel {
    /** [onText] receives the full text of the reply so far each time it grows. */
    suspend fun send(input: ModelInput, onText: (String) -> Unit): ModelReply
}

sealed interface AgentEvent {
    data class Text(val fullText: String) : AgentEvent
    data class ToolStarted(val request: ToolRequest) : AgentEvent
    data class ToolFinished(val request: ToolRequest, val result: ToolResult) : AgentEvent
}

/** A question for the user. With a [draft], the user can edit the text before saying yes. */
data class Approval(val question: String, val detail: String, val draft: String? = null)

data class Answer(val approved: Boolean, val draft: String? = null)

fun interface Approver {
    suspend fun ask(approval: Approval): Answer
}

/**
 * The agent loop: ask the model, run the tools it wants, hand the results back, and repeat until it
 * answers in words. Small models can get stuck calling tools forever, so rounds are limited and an
 * identical call is never run twice in one turn.
 */
class Agent(
    private val model: ChatModel,
    private val tools: ToolRegistry,
    private val maxRounds: Int = 5,
    /** Show what a tool did as the answer. Very small models garble results when they retell them. */
    private val answerWithResults: Boolean = false,
) {
    suspend fun run(userText: String, onEvent: (AgentEvent) -> Unit): String {
        var input: ModelInput = ModelInput.User(userText)
        val alreadyRun = mutableMapOf<ToolRequest, ToolResult>()
        var lastSummary = ""

        repeat(maxRounds) {
            val reply = model.send(input) { onEvent(AgentEvent.Text(it)) }
            if (reply.toolRequests.isEmpty()) {
                val text = reply.text.trim().ifEmpty { lastSummary.ifEmpty { EMPTY_REPLY } }
                return if (reply.truncated) "$text\n\n$TRUNCATED" else text
            }
            var ranSomethingNew = false
            val results = reply.toolRequests.map { request ->
                val known = alreadyRun[request]
                val result = known ?: run {
                    ranSomethingNew = true
                    onEvent(AgentEvent.ToolStarted(request))
                    tools.run(request).also {
                        alreadyRun[request] = it
                        onEvent(AgentEvent.ToolFinished(request, it))
                    }
                }
                if (result.endsTurn) return result.summary
                lastSummary = result.summary
                request to result
            }
            if (answerWithResults && results.all { it.second.ok }) return results.joinToString("\n") { it.second.summary }
            // The model is only repeating itself, so another round would not help.
            if (!ranSomethingNew) return lastSummary
            input = ModelInput.ToolResults(results)
        }
        return "$lastSummary\n\n$TOO_MANY_STEPS"
    }

    companion object {
        const val EMPTY_REPLY = "I couldn't come up with an answer. Try asking in a different way."
        const val TRUNCATED = "(I ran out of room in this chat. Start a new chat to continue.)"
        const val TOO_MANY_STEPS = "I stopped here because this was taking too many steps."
    }
}
