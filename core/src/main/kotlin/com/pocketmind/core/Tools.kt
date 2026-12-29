package com.pocketmind.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add

data class Param(val name: String, val type: String, val description: String, val required: Boolean = true)

/** One thing the agent can do. */
class Tool(
    val name: String,
    val description: String,
    val params: List<Param> = emptyList(),
    /** With guardrails on, the user has to agree to this first. Returns null when there is nothing to ask. */
    val confirm: ((Args) -> Approval?)? = null,
    /** Whether a request looks like it is about this tool. Narrows the choice for small models. */
    val fits: (String) -> Boolean = { false },
    val action: suspend (Args) -> ToolResult,
) {
    /** The function description the model sees. */
    fun schema(): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        putJsonObject("parameters") {
            put("type", "object")
            putJsonObject("properties") {
                params.forEach { p ->
                    putJsonObject(p.name) {
                        put("type", p.type)
                        put("description", p.description)
                    }
                }
            }
            putJsonArray("required") { params.filter { it.required }.forEach { add(it.name) } }
        }
    }
}

class BadArgument(message: String) : Exception(message)

/** Reads tool arguments leniently, because small models often send "7" for 7 or 7.0 for 7. */
class Args(private val json: JsonObject) {
    fun textOrNull(name: String): String? =
        (json[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    fun text(name: String): String = textOrNull(name) ?: throw BadArgument("'$name' is missing")

    fun intOrNull(name: String): Int? {
        val raw = textOrNull(name) ?: return null
        val number = raw.toDoubleOrNull()
        if (number == null || number % 1.0 != 0.0 || number !in -1e9..1e9) {
            throw BadArgument("'$name' must be a whole number, not '$raw'")
        }
        return number.toInt()
    }

    fun int(name: String, range: IntRange): Int {
        val value = intOrNull(name) ?: throw BadArgument("'$name' is missing")
        if (value !in range) throw BadArgument("'$name' must be from ${range.first} to ${range.last}")
        return value
    }

    fun bool(name: String): Boolean = when (text(name).lowercase()) {
        "true", "on", "yes", "1" -> true
        "false", "off", "no", "0" -> false
        else -> throw BadArgument("'$name' must be true or false")
    }
}

class ToolRegistry(val tools: List<Tool>, private val approver: Approver, private val guardrailsOn: () -> Boolean) {
    private val byName = tools.associateBy { it.name }

    fun find(name: String): Tool? = byName[name]

    suspend fun run(request: ToolRequest): ToolResult {
        val tool = byName[request.name]
            ?: return ToolResult.error("There is no tool called '${request.name}'. Tools: ${byName.keys.joinToString()}")
        return try {
            val args = Args(request.arguments)
            tool.params.filter { it.required }.forEach { args.text(it.name) }
            val question = if (guardrailsOn()) tool.confirm?.invoke(args) else null
            if (question != null && !approver.ask(question).approved) {
                DECLINED
            } else {
                tool.action(args)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadArgument) {
            ToolResult.error(e.message ?: "bad argument")
        } catch (e: Exception) {
            ToolResult.error("${tool.name} failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * The tools a request seems to be about. A small model chooses well among a few tools and badly
     * among twenty. Falls back to every tool when nothing matches, for example in another language.
     */
    fun shortlist(request: String): List<Tool> = tools.filter { it.fits(request) }.ifEmpty { tools }

    companion object {
        val DECLINED = ToolResult("The user said no. Do not try again.", "You chose not to do this.", ok = false)
    }
}

/** Matches requests that contain any of these words, or words that start with them. */
fun about(vararg words: String): (String) -> Boolean {
    val pattern = Regex("(?<![\\p{L}\\p{N}])(?:${words.joinToString("|")})", RegexOption.IGNORE_CASE)
    return { pattern.containsMatchIn(it) }
}

/** Some small models write a tool call as plain text instead of in the agreed form. */
fun toolCallInText(text: String, known: Set<String>): ToolRequest? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    val json = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject }.getOrNull() ?: return null
    val name = (json["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in known } ?: return null
    return ToolRequest(name, json["arguments"] as? JsonObject ?: json["parameters"] as? JsonObject ?: JsonObject(emptyMap()))
}
