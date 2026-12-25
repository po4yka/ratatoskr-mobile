package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

enum class MessageRole { User, Assistant, System, Tool, Unknown }

data class ListEntry(
    val depth: Int,
    val text: String,
)

/** What a block shows. Every text is plain text of the source. */
sealed interface BlockContent {
    data class Heading(
        val level: Int,
        val text: String,
    ) : BlockContent

    data class Paragraph(
        val text: String,
    ) : BlockContent

    data class Quote(
        val text: String,
    ) : BlockContent

    /** Markdown stays as it was written, because the app does not interpret it. */
    data class Markdown(
        val text: String,
    ) : BlockContent

    data class Message(
        val role: MessageRole,
        val text: String,
    ) : BlockContent

    data class Entries(
        val ordered: Boolean,
        val items: List<ListEntry>,
    ) : BlockContent

    data class Code(
        val language: String?,
        val text: String,
    ) : BlockContent

    data class Table(
        val header: List<String>,
        val rows: List<List<String>>,
    ) : BlockContent

    /** A kind that this version does not know, with its text when it has one. */
    data class Other(
        val text: String?,
    ) : BlockContent
}

data class DocumentBlock(
    val inContext: Boolean,
    val content: BlockContent,
)

/** The blocks of the loaded entries in reading order. The entries of one long block are joined. */
fun documentBlocks(entries: List<JsonObject>): List<DocumentBlock> {
    val blocks = mutableListOf<MutableList<JsonObject>>()
    var open = false
    entries.forEach { entry ->
        val last = blocks.lastOrNull()
        if (open && last != null && last.first().text("block_id") == entry.text("block_id")) {
            last += entry
        } else {
            blocks += mutableListOf(entry)
        }
        open = entry.flag("continues")
    }
    return blocks.map { DocumentBlock(inContext = it.first().flag("in_context"), content = blockContent(it)) }
}

private fun blockContent(entries: List<JsonObject>): BlockContent {
    val first = entries.first()
    val text = entries.joinToString("") { it.text("text").orEmpty() }
    return when (first.text("kind")) {
        "heading" -> BlockContent.Heading((first["level"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, 6) ?: 1, text)
        "paragraph" -> BlockContent.Paragraph(text)
        "quote" -> BlockContent.Quote(text)
        "markdown" -> BlockContent.Markdown(text)
        "message" -> BlockContent.Message(messageRole(first.text("role")), text)
        "list" ->
            BlockContent.Entries(
                ordered = first.flag("ordered"),
                items =
                    entries.flatMap { it.array("items") }.filterIsInstance<JsonObject>().map { item ->
                        ListEntry((item["depth"] as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0) ?: 0, item.text("text").orEmpty())
                    },
            )
        "code" -> BlockContent.Code(first.text("language"), text)
        "table" ->
            BlockContent.Table(
                header = first.array("header").map { it.asText().orEmpty() },
                rows =
                    entries.flatMap { it.array("rows") }.filterIsInstance<JsonArray>().map { row ->
                        row.map { it.asText().orEmpty() }
                    },
            )
        else -> BlockContent.Other(text.ifEmpty { null })
    }
}

private fun messageRole(role: String?) =
    when (role) {
        "user" -> MessageRole.User
        "assistant" -> MessageRole.Assistant
        "system" -> MessageRole.System
        "tool" -> MessageRole.Tool
        else -> MessageRole.Unknown
    }

/** A list item with the marker that shows its place. */
data class MarkedEntry(
    val depth: Int,
    val marker: String,
    val text: String,
)

/** The contract tells only of the top level whether it is ordered, so nested items get a bullet. */
fun BlockContent.Entries.marked(): List<MarkedEntry> {
    val path = mutableListOf<Int>()
    var number = 0
    return items.map { item ->
        while (path.isNotEmpty() && path.last() >= item.depth) path.removeAt(path.lastIndex)
        val depth = path.size
        path += item.depth
        val marker = if (depth == 0 && ordered) "${++number}." else "•"
        MarkedEntry(depth, marker, item.text)
    }
}

enum class AnalysisPoints { KeyPoints, Decisions }

/** What an analysis says about its own limits. */
enum class AnalysisLimit { LittleText, NoReadme }

data class AnalysisResultView(
    val summary: String,
    val pointsKind: AnalysisPoints? = null,
    val points: List<String> = emptyList(),
    val topics: List<String> = emptyList(),
    val excerpt: String? = null,
    val limit: AnalysisLimit? = null,
)

private val RESULTS_WITH_TOPICS =
    setOf("repository_analysis_v1", "social_analysis_v1", "archive_project_analysis_v1", "note_analysis_v1")

/** The result as the reader shows it, or null for a version that this app does not know. */
fun analysisResultView(analysis: LibraryAnalysis): AnalysisResultView? {
    val result = JsonObject(analysis.result)
    val summary = result.text("summary") ?: return null

    fun points(field: String) = result.array(field).mapNotNull { (it as? JsonObject)?.text("text") }
    return when (analysis.contractVersion) {
        "article_v1" -> AnalysisResultView(summary, AnalysisPoints.KeyPoints, points("key_points"))
        "archive_analysis_v1" -> AnalysisResultView(summary, AnalysisPoints.Decisions, points("decisions"))
        in RESULTS_WITH_TOPICS ->
            AnalysisResultView(
                summary = summary,
                topics = result.array("topics").mapNotNull { it.asText() },
                excerpt = result.text("evidence_excerpt"),
                limit =
                    when {
                        result.text("confidence") == "limited" -> AnalysisLimit.LittleText
                        result.text("readme_evidence") == "absent" -> AnalysisLimit.NoReadme
                        else -> null
                    },
            )
        else -> null
    }
}

data class SnippetPart(
    val text: String,
    val matched: Boolean,
)

/** Splits a search snippet at the marks of a match. The rest is plain text, and a mark that was cut is dropped. */
fun snippetParts(snippet: String): List<SnippetPart> {
    val parts = mutableListOf<SnippetPart>()
    var matched = false
    var rest = CUT_MARK.replace(snippet, "")
    while (rest.isNotEmpty()) {
        val mark = MARK.find(rest)
        val text = if (mark == null) rest else rest.substring(0, mark.range.first)
        if (text.isNotEmpty()) parts += SnippetPart(text, matched)
        if (mark == null) break
        matched = mark.value == "<b>"
        rest = rest.substring(mark.range.last + 1)
    }
    return parts
}

private val MARK = Regex("</?b>")
private val CUT_MARK = Regex("</?b?$")

private fun JsonElement.asText(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject.text(name: String): String? = this[name]?.asText()

private fun JsonObject.flag(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull == true

private fun JsonObject.array(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()
