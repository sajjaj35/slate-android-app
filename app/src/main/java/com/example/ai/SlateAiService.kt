package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.ChatMessage
import com.example.data.MessageRole
import com.example.data.ToolOutput
import com.example.data.WorkMode
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "SlateAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class SlateAiService {

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun buildChatModel(
        modelName: String,
        level: ThinkingLevel,
        mode: WorkMode,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content {
            text(mode.systemPrompt)
        },
    )

    private fun buildStructuredModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        instruction: String,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = 4096
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content {
            text(instruction)
        },
    )

    // Lazy models for each structured tool (mirrors schema & instructions across primary/fallback)
    private val summarySchema = Schema.obj(
        properties = mapOf(
            "headline" to Schema.string(description = "A concise 4-8 word title for the summary"),
            "tldr" to Schema.string(description = "A crisp 1-2 sentence executive takeaway"),
            "keyPoints" to Schema.array(
                items = Schema.string(),
                description = "3 to 6 sharpest key takeaways"
            ),
            "actionItems" to Schema.array(
                items = Schema.string(),
                description = "Up to 5 concrete next steps or decisions implied by the text"
            ),
        ),
        optionalProperties = listOf("actionItems")
    )
    private val primarySummaryModel by lazy {
        buildStructuredModel(
            PRIMARY_MODEL,
            ThinkingLevel.LOW,
            summarySchema,
            "You are Slate Summarizer. Distill long or messy text into a tight headline, TL;DR, key points, and concrete action items."
        )
    }
    private val fallbackSummaryModel by lazy {
        buildStructuredModel(
            FALLBACK_MODEL,
            ThinkingLevel.MINIMAL,
            summarySchema,
            "You are Slate Summarizer. Distill long or messy text into a tight headline, TL;DR, key points, and concrete action items."
        )
    }

    private val rewriteSchema = Schema.obj(
        properties = mapOf(
            "subject" to Schema.string(description = "Suggested subject line or short heading"),
            "body" to Schema.string(description = "The polished rewritten text ready to copy and send"),
            "editsMade" to Schema.array(
                items = Schema.string(),
                description = "2 to 4 brief bullets explaining the improvements made"
            ),
        ),
        optionalProperties = listOf("subject")
    )
    private val primaryRewriteModel by lazy {
        buildStructuredModel(
            PRIMARY_MODEL,
            ThinkingLevel.LOW,
            rewriteSchema,
            "You are Slate Editor. Rewrite text to match the requested tone and format cleanly without losing factual meaning."
        )
    }
    private val fallbackRewriteModel by lazy {
        buildStructuredModel(
            FALLBACK_MODEL,
            ThinkingLevel.MINIMAL,
            rewriteSchema,
            "You are Slate Editor. Rewrite text to match the requested tone and format cleanly without losing factual meaning."
        )
    }

    private val taskPlanSchema = Schema.obj(
        properties = mapOf(
            "goal" to Schema.string(description = "Short clear title of the goal"),
            "firstMove" to Schema.string(description = "The single highest-leverage 10-minute action to start right now"),
            "steps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Short action verb title"),
                        "detail" to Schema.string(description = "Clear description of what done looks like"),
                        "priority" to Schema.enumeration(listOf("High", "Medium", "Low")),
                        "effort" to Schema.string(description = "Compact effort estimate such as 15m, 1h, or 1d"),
                    )
                ),
                description = "4 to 8 ordered, realistic execution steps"
            ),
        )
    )
    private val primaryTaskPlanModel by lazy {
        buildStructuredModel(
            PRIMARY_MODEL,
            ThinkingLevel.LOW,
            taskPlanSchema,
            "You are Slate Planner. Break any goal into realistic ordered steps with priority, effort estimates, and one immediate first move."
        )
    }
    private val fallbackTaskPlanModel by lazy {
        buildStructuredModel(
            FALLBACK_MODEL,
            ThinkingLevel.MINIMAL,
            taskPlanSchema,
            "You are Slate Planner. Break any goal into realistic ordered steps with priority, effort estimates, and one immediate first move."
        )
    }

    private val ideaSetSchema = Schema.obj(
        properties = mapOf(
            "theme" to Schema.string(description = "Short title capturing the brainstorm focus"),
            "recommendedExperiment" to Schema.string(description = "Fastest low-cost experiment to validate the best idea first"),
            "ideas" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Memorable 2-5 word concept name"),
                        "angle" to Schema.string(description = "One-to-two sentence explanation of what makes this angle distinct"),
                        "upside" to Schema.string(description = "Main strength or leverage of this idea"),
                        "firstStep" to Schema.string(description = "Smallest concrete step to test it"),
                    )
                ),
                description = "4 to 6 genuinely distinct ideas"
            ),
        )
    )
    private val primaryIdeaModel by lazy {
        buildStructuredModel(
            PRIMARY_MODEL,
            ThinkingLevel.LOW,
            ideaSetSchema,
            "You are Slate Idea Lab. Generate genuinely distinct, non-generic ideas ranging from practical to bold, with upside and a first step."
        )
    }
    private val fallbackIdeaModel by lazy {
        buildStructuredModel(
            FALLBACK_MODEL,
            ThinkingLevel.MINIMAL,
            ideaSetSchema,
            "You are Slate Idea Lab. Generate genuinely distinct, non-generic ideas ranging from practical to bold, with upside and a first step."
        )
    }

    private val codeReviewSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Concise explanation of the solution or review findings"),
            "language" to Schema.string(description = "Lowercase programming language tag like kotlin, python, sql, or typescript"),
            "code" to Schema.string(description = "Clean, ready-to-use code or refactored snippet"),
            "highlights" to Schema.array(
                items = Schema.string(),
                description = "Key design choices or improvements made"
            ),
            "watchOuts" to Schema.array(
                items = Schema.string(),
                description = "Edge cases, bugs, or security considerations to check"
            ),
        ),
        optionalProperties = listOf("watchOuts")
    )
    private val primaryCodeModel by lazy {
        buildStructuredModel(
            PRIMARY_MODEL,
            ThinkingLevel.LOW,
            codeReviewSchema,
            "You are Slate Code Helper, a staff engineer. Write or refactor clean, idiomatic code and call out important edge cases."
        )
    }
    private val fallbackCodeModel by lazy {
        buildStructuredModel(
            FALLBACK_MODEL,
            ThinkingLevel.MINIMAL,
            codeReviewSchema,
            "You are Slate Code Helper, a staff engineer. Write or refactor clean, idiomatic code and call out important edge cases."
        )
    }

    // --- Streaming Multi-Turn Chat with Optional Image ---

    suspend fun streamChatTurn(
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        attachedImage: Bitmap?,
        mode: WorkMode,
        onPartialText: (String) -> Unit,
    ): String {
        val chatHistory: List<Content> = historyMessages.takeLast(18).map { msg ->
            val roleStr = if (msg.messageRole == MessageRole.USER) "user" else "model"
            content(role = roleStr) { text(msg.text) }
        }

        val promptContent: Content = content {
            if (attachedImage != null) {
                image(attachedImage)
            }
            text(userPrompt)
        }

        val primary = buildChatModel(PRIMARY_MODEL, ThinkingLevel.LOW, mode)
        val fallback = buildChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, mode)

        return runWithFallback(primary = primary, fallback = fallback) { model ->
            val chat = model.startChat(history = chatHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    // --- Quick Title Generator ---

    suspend fun suggestSessionTitle(firstPrompt: String): String {
        val clean = firstPrompt.replace('\n', ' ').trim()
        if (clean.length <= 42) return clean.ifEmpty { "New workspace" }
        return clean.take(40).substringBeforeLast(' ').ifEmpty { clean.take(40) } + "…"
    }

    // --- Structured Tool Runners ---

    private suspend fun streamStructuredJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String,
    ): JSONObject {
        val raw = runWithFallback(primary = primary, fallback = fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        check(raw.isNotBlank()) { "Model returned an empty response. Please try again." }
        return JSONObject(raw)
    }

    suspend fun runSummarize(input: String): ToolOutput.Summary {
        val json = streamStructuredJson(
            primarySummaryModel,
            fallbackSummaryModel,
            "Summarize the following content:\n\n$input"
        )
        return ToolOutput.Summary(
            headline = json.optString("headline", "Summary"),
            tldr = json.optString("tldr", ""),
            keyPoints = json.optStringList("keyPoints"),
            actionItems = json.optStringList("actionItems"),
        )
    }

    suspend fun runRewrite(input: String, tone: String, format: String): ToolOutput.Rewrite {
        val json = streamStructuredJson(
            primaryRewriteModel,
            fallbackRewriteModel,
            "Rewrite the draft below.\nTarget tone: $tone\nTarget format: $format\n\nDraft:\n$input"
        )
        return ToolOutput.Rewrite(
            tone = tone,
            format = format,
            subject = json.optString("subject", ""),
            body = json.optString("body", ""),
            editsMade = json.optStringList("editsMade"),
        )
    }

    suspend fun runTaskPlan(goal: String): ToolOutput.TaskPlan {
        val json = streamStructuredJson(
            primaryTaskPlanModel,
            fallbackTaskPlanModel,
            "Break this goal into a clear execution plan:\n\n$goal"
        )
        val stepsArray = json.optJSONArray("steps")
        val steps = buildList {
            if (stepsArray != null) {
                for (i in 0 until stepsArray.length()) {
                    val obj = stepsArray.optJSONObject(i) ?: continue
                    add(
                        ToolOutput.TaskStep(
                            title = obj.optString("title", "Step ${i + 1}"),
                            detail = obj.optString("detail", ""),
                            priority = obj.optString("priority", "Medium"),
                            effort = obj.optString("effort", "30m"),
                        )
                    )
                }
            }
        }
        return ToolOutput.TaskPlan(
            goal = json.optString("goal", goal.take(60)),
            firstMove = json.optString("firstMove", ""),
            steps = steps,
        )
    }

    suspend fun runIdeaLab(topic: String): ToolOutput.IdeaSet {
        val json = streamStructuredJson(
            primaryIdeaModel,
            fallbackIdeaModel,
            "Brainstorm distinct, high-leverage ideas for:\n\n$topic"
        )
        val arr = json.optJSONArray("ideas")
        val ideas = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        ToolOutput.IdeaItem(
                            name = obj.optString("name", "Idea ${i + 1}"),
                            angle = obj.optString("angle", ""),
                            upside = obj.optString("upside", ""),
                            firstStep = obj.optString("firstStep", ""),
                        )
                    )
                }
            }
        }
        return ToolOutput.IdeaSet(
            theme = json.optString("theme", topic.take(60)),
            recommendedExperiment = json.optString("recommendedExperiment", ""),
            ideas = ideas,
        )
    }

    suspend fun runCodeHelper(prompt: String): ToolOutput.CodeReview {
        val json = streamStructuredJson(
            primaryCodeModel,
            fallbackCodeModel,
            "Help with the following code request (review, explain, refactor, or draft):\n\n$prompt"
        )
        return ToolOutput.CodeReview(
            summary = json.optString("summary", "Code response"),
            language = json.optString("language", "kotlin"),
            code = json.optString("code", ""),
            highlights = json.optStringList("highlights"),
            watchOuts = json.optStringList("watchOuts"),
        )
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optString(idx).takeIf { it.isNotBlank() }
        }
    }
}
