package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class WorkMode(
    val displayName: String,
    val tagline: String,
    val systemPrompt: String,
    val starterPrompts: List<String>,
) {
    GENERAL(
        displayName = "General",
        tagline = "Clear thinking, fast answers, everyday help",
        systemPrompt = "You are Slate, a calm, sharp AI work partner. Give concise, well-structured, directly actionable answers. Use short headings, bullet points, and bold key terms when helpful. Skip fluff and filler.",
        starterPrompts = listOf(
            "Turn my rough notes into a crisp 1-page plan",
            "Compare 3 approaches to prioritize a busy week",
            "Explain a complex concept simply with an analogy",
        ),
    ),
    WRITER(
        displayName = "Writer",
        tagline = "Sharp drafts, emails, briefs, and tone polish",
        systemPrompt = "You are Slate in Writer mode, a senior editor and copywriter. Produce crisp, natural, persuasive prose free of clichés and corporate jargon. Match the requested audience and offer quick refinements.",
        starterPrompts = listOf(
            "Draft a polite but firm follow-up email",
            "Rewrite this announcement so it sounds human",
            "Outline a 60-second product pitch deck script",
        ),
    ),
    CODER(
        displayName = "Coder",
        tagline = "Clean architecture, debugging, and reviews",
        systemPrompt = "You are Slate in Coder mode, a pragmatic staff engineer. Provide clean, idiomatic code in fenced blocks with language tags, highlight subtle edge cases or bugs, and explain trade-offs concisely.",
        starterPrompts = listOf(
            "Spot bugs and edge cases in this snippet",
            "Design a clean state model for an async workflow",
            "Write a SQL query or regex and explain each part",
        ),
    ),
    ANALYST(
        displayName = "Analyst",
        tagline = "Trade-offs, frameworks, and structured decisions",
        systemPrompt = "You are Slate in Analyst mode, a rigorous strategist. Break decisions into assumptions, risks, trade-offs, and clear next tests. Use compact markdown comparisons and flag unknowns honestly.",
        starterPrompts = listOf(
            "List the top 5 risks in launching before next month",
            "Build a quick decision matrix for two options",
            "Summarize what metrics actually matter for this goal",
        ),
    ),
    BRAINSTORM(
        displayName = "Brainstorm",
        tagline = "Fresh angles, names, hooks, and experiments",
        systemPrompt = "You are Slate in Brainstorm mode, a creative partner. Generate genuinely distinct angles ranging from practical to bold. Group ideas clearly and recommend the fastest experiment to test first.",
        starterPrompts = listOf(
            "Give me 8 memorable names for a minimalist app",
            "Pitch 5 low-cost ways to test an idea this weekend",
            "Flip this problem upside down for fresh angles",
        ),
    );

    companion object {
        fun fromRaw(raw: String): WorkMode =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class MessageRole {
    USER,
    MODEL;

    companion object {
        fun fromRaw(raw: String): MessageRole =
            entries.firstOrNull { it.name == raw } ?: USER
    }
}

enum class NoteSource(val label: String) {
    CHAT("Chat"),
    SUMMARIZE("Summary"),
    REWRITE("Rewrite"),
    TASKS("Tasks"),
    IDEAS("Ideas"),
    CODE("Code"),
    MANUAL("Note");

    companion object {
        fun fromRaw(raw: String): NoteSource =
            entries.firstOrNull { it.name == raw } ?: MANUAL
    }
}

enum class ToolKind(
    val title: String,
    val subtitle: String,
    val placeholder: String,
    val source: NoteSource,
) {
    SUMMARIZE(
        title = "Summarize",
        subtitle = "TL;DR, key takeaways & action items",
        placeholder = "Paste an article, meeting transcript, or messy notes...",
        source = NoteSource.SUMMARIZE,
    ),
    REWRITE(
        title = "Rewrite",
        subtitle = "Sharpen tone and format instantly",
        placeholder = "Paste a rough draft, message, or email to polish...",
        source = NoteSource.REWRITE,
    ),
    TASKS(
        title = "Task Plan",
        subtitle = "Break a goal into ordered next steps",
        placeholder = "Describe a project, launch, or goal you want to ship...",
        source = NoteSource.TASKS,
    ),
    IDEAS(
        title = "Idea Lab",
        subtitle = "Fresh angles with risks and first tests",
        placeholder = "Share a problem, theme, or product you're exploring...",
        source = NoteSource.IDEAS,
    ),
    CODE(
        title = "Code Helper",
        subtitle = "Review, explain, refactor, or draft code",
        placeholder = "Paste a snippet or describe the function you need...",
        source = NoteSource.CODE,
    ),
}

// --- Firestore Models (@Keep + @IgnoreExtraProperties + defaults) ---

@Keep
@IgnoreExtraProperties
data class ChatSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New workspace",
    val mode: String = WorkMode.GENERAL.name,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val workMode: WorkMode get() = WorkMode.fromRaw(mode)
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val text: String = "",
    val hasAttachment: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
) {
    val messageRole: MessageRole get() = MessageRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class VaultNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val source: String = NoteSource.MANUAL.name,
    val pinned: Boolean = false,
    val tags: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val noteSource: NoteSource get() = NoteSource.fromRaw(source)
}

// --- Structured Tool Outputs ---

sealed interface ToolOutput {
    val suggestedTitle: String
    fun toMarkdown(): String

    data class Summary(
        val headline: String,
        val tldr: String,
        val keyPoints: List<String>,
        val actionItems: List<String>,
    ) : ToolOutput {
        override val suggestedTitle: String get() = headline.ifBlank { "Summary" }
        override fun toMarkdown(): String = buildString {
            appendLine("## $headline")
            appendLine()
            appendLine("**TL;DR:** $tldr")
            if (keyPoints.isNotEmpty()) {
                appendLine()
                appendLine("### Key Takeaways")
                keyPoints.forEach { appendLine("- $it") }
            }
            if (actionItems.isNotEmpty()) {
                appendLine()
                appendLine("### Action Items")
                actionItems.forEach { appendLine("- $it") }
            }
        }.trim()
    }

    data class Rewrite(
        val tone: String,
        val format: String,
        val subject: String,
        val body: String,
        val editsMade: List<String>,
    ) : ToolOutput {
        override val suggestedTitle: String get() = subject.ifBlank { "$tone $format" }
        override fun toMarkdown(): String = buildString {
            if (subject.isNotBlank()) {
                appendLine("**$subject**")
                appendLine()
            }
            appendLine(body)
            if (editsMade.isNotEmpty()) {
                appendLine()
                appendLine("### Improvements")
                editsMade.forEach { appendLine("- $it") }
            }
        }.trim()
    }

    data class TaskPlan(
        val goal: String,
        val firstMove: String,
        val steps: List<TaskStep>,
    ) : ToolOutput {
        override val suggestedTitle: String get() = goal.ifBlank { "Task Plan" }
        override fun toMarkdown(): String = buildString {
            appendLine("## $goal")
            appendLine()
            appendLine("**Start here:** $firstMove")
            if (steps.isNotEmpty()) {
                appendLine()
                appendLine("### Action Plan")
                steps.forEachIndexed { idx, s ->
                    appendLine("${idx + 1}. **${s.title}** (${s.priority} · ${s.effort}) — ${s.detail}")
                }
            }
        }.trim()
    }

    data class TaskStep(
        val title: String,
        val detail: String,
        val priority: String,
        val effort: String,
    )

    data class IdeaSet(
        val theme: String,
        val recommendedExperiment: String,
        val ideas: List<IdeaItem>,
    ) : ToolOutput {
        override val suggestedTitle: String get() = theme.ifBlank { "Ideas" }
        override fun toMarkdown(): String = buildString {
            appendLine("## $theme")
            appendLine()
            appendLine("**Fastest test:** $recommendedExperiment")
            ideas.forEachIndexed { idx, idea ->
                appendLine()
                appendLine("### ${idx + 1}. ${idea.name}")
                appendLine(idea.angle)
                appendLine("- **Upside:** ${idea.upside}")
                appendLine("- **Next step:** ${idea.firstStep}")
            }
        }.trim()
    }

    data class IdeaItem(
        val name: String,
        val angle: String,
        val upside: String,
        val firstStep: String,
    )

    data class CodeReview(
        val summary: String,
        val language: String,
        val code: String,
        val highlights: List<String>,
        val watchOuts: List<String>,
    ) : ToolOutput {
        override val suggestedTitle: String get() = summary.take(80).ifBlank { "Code Helper" }
        override fun toMarkdown(): String = buildString {
            appendLine(summary)
            if (code.isNotBlank()) {
                appendLine()
                appendLine("```$language")
                appendLine(code)
                appendLine("```")
            }
            if (highlights.isNotEmpty()) {
                appendLine()
                appendLine("### Improvements")
                highlights.forEach { appendLine("- $it") }
            }
            if (watchOuts.isNotEmpty()) {
                appendLine()
                appendLine("### Watch Out For")
                watchOuts.forEach { appendLine("- $it") }
            }
        }.trim()
    }
}
