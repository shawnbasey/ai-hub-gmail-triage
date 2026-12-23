package com.local.gmailtriage.gmail

import com.local.gmailtriage.schema.TriageActionPayload
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * In-memory OAuth access token cache.
 * Tokens are intentionally NEVER written to SharedPreferences, Room, or disk.
 */
object GmailAuthSession {
    private const val EXPIRY_BUFFER_MS = 300_000L

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var expiresAtMs: Long = 0L

    fun setToken(token: String, expiresInSeconds: Long = 3599L) {
        accessToken = token.trim().ifEmpty { null }
        expiresAtMs = System.currentTimeMillis() + (expiresInSeconds * 1000L) - EXPIRY_BUFFER_MS
    }

    fun getValidToken(): String? {
        val current = accessToken ?: return null
        if (System.currentTimeMillis() >= expiresAtMs) {
            clear()
            return null
        }
        return current
    }

    fun clear() {
        accessToken = null
        expiresAtMs = 0L
    }
}

@Serializable
data class GmailLabelDto(
    val id: String,
    val name: String,
    val type: String? = null
)

@Serializable
private data class GmailLabelsResponse(
    val labels: List<GmailLabelDto> = emptyList()
)

@Serializable
private data class GmailMessageRef(
    val id: String
)

@Serializable
private data class GmailMessagesListResponse(
    val messages: List<GmailMessageRef> = emptyList()
)

@Serializable
private data class BatchModifyBody(
    val ids: List<String>,
    val addLabelIds: List<String> = emptyList(),
    val removeLabelIds: List<String> = emptyList()
)

data class TriageExecutionResult(
    val matchedCount: Int,
    val modifiedCount: Int,
    val detail: String
)

/**
 * Lightweight Gmail REST API v1 client for confirmed batch triage operations.
 * Uses narrow least-privilege OAuth scope: https://www.googleapis.com/auth/gmail.modify
 */
class GmailApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun listLabels(accessToken: String): List<GmailLabelDto> {
        val req = Request.Builder()
            .url("https://gmail.googleapis.com/gmail/v1/users/me/labels")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            handleHttpErrors(res.code, body)
            return json.decodeFromString<GmailLabelsResponse>(body).labels
        }
    }

    fun searchMessageIds(accessToken: String, query: String, maxResults: Int): List<String> {
        val url = "https://gmail.googleapis.com/gmail/v1/users/me/messages".toHttpUrl()
            .newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("maxResults", maxResults.coerceIn(1, 500).toString())
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            handleHttpErrors(res.code, body)
            return json.decodeFromString<GmailMessagesListResponse>(body).messages.map { it.id }
        }
    }

    fun batchModify(
        accessToken: String,
        messageIds: List<String>,
        addLabelIds: List<String> = emptyList(),
        removeLabelIds: List<String> = emptyList()
    ): Int {
        var modified = 0
        messageIds.chunked(100).forEach { chunk ->
            val payload = json.encodeToString(
                BatchModifyBody(
                    ids = chunk,
                    addLabelIds = addLabelIds,
                    removeLabelIds = removeLabelIds
                )
            )
            val req = Request.Builder()
                .url("https://gmail.googleapis.com/gmail/v1/users/me/messages/batchModify")
                .header("Authorization", "Bearer $accessToken")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                handleHttpErrors(res.code, body)
                modified += chunk.size
            }
        }
        return modified
    }

    fun trashMessages(accessToken: String, messageIds: List<String>): Int {
        var trashed = 0
        messageIds.forEach { id ->
            val req = Request.Builder()
                .url("https://gmail.googleapis.com/gmail/v1/users/me/messages/$id/trash")
                .header("Authorization", "Bearer $accessToken")
                .post("".toRequestBody(jsonMediaType))
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                handleHttpErrors(res.code, body)
                trashed++
            }
        }
        return trashed
    }

    fun executeTriageAction(
        accessToken: String,
        action: TriageActionPayload
    ): TriageExecutionResult {
        val ids = searchMessageIds(accessToken, action.matchQuery, action.maxMessages)
        if (ids.isEmpty()) {
            return TriageExecutionResult(0, 0, "No messages matched '${action.matchQuery}'.")
        }

        val modified = when (action.action) {
            "archive" -> batchModify(accessToken, ids, removeLabelIds = listOf("INBOX"))
            "mark_read" -> batchModify(accessToken, ids, removeLabelIds = listOf("UNREAD"))
            "move_to_label" -> {
                val targetName = action.targetLabel?.trim().orEmpty()
                val label = listLabels(accessToken).firstOrNull {
                    it.name.equals(targetName, ignoreCase = true) || it.id == targetName
                } ?: throw IllegalArgumentException("Gmail label '$targetName' not found.")
                batchModify(
                    accessToken = accessToken,
                    messageIds = ids,
                    addLabelIds = listOf(label.id),
                    removeLabelIds = listOf("INBOX")
                )
            }
            "trash" -> trashMessages(accessToken, ids)
            else -> throw IllegalArgumentException("Unsupported action '${action.action}'.")
        }

        return TriageExecutionResult(
            matchedCount = ids.size,
            modifiedCount = modified,
            detail = "Applied '${action.action}' to $modified message(s)."
        )
    }

    private fun handleHttpErrors(code: Int, body: String) {
        if (code == 401) {
            GmailAuthSession.clear()
            throw IOException("401 Unauthorized: Gmail OAuth session expired. Re-authorize in Gmail Triage.")
        }
        if (code !in 200..299) {
            throw IOException("Gmail API error ($code): $body")
        }
    }
}
