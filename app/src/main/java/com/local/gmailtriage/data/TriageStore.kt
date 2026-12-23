package com.local.gmailtriage.data

import android.content.Context
import com.aihost.contract.AiHostContract
import com.aihost.contract.IpcQueryRequestDto
import com.aihost.contract.IpcQueryResponseDto
import com.aihost.contract.IpcRecordDto
import com.local.gmailtriage.schema.GmailTriageSchemas
import com.local.gmailtriage.schema.TriageActionPayload
import com.local.gmailtriage.schema.TriageRulePayload
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.Instant

/**
 * Local on-device store for confirmed Gmail triage rules and executed triage actions.
 * Stored exclusively in app-private storage (no cloud sync, no OAuth tokens persisted).
 */
class TriageStore private constructor(private val storageFile: File) {

    private val lock = Any()
    private val records: MutableList<IpcRecordDto> = mutableListOf()

    init {
        loadFromDisk()
    }

    fun listAll(): List<IpcRecordDto> = synchronized(lock) { records.toList() }

    fun saveRule(rule: TriageRulePayload): IpcRecordDto = synchronized(lock) {
        val nextIndex = records.count { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_RULE } + 1
        val record = IpcRecordDto(
            id = "gml_rule_%02d".format(nextIndex),
            shapeName = GmailTriageSchemas.SHAPE_TRIAGE_RULE,
            payloadJson = AiHostContract.strictWireJson.encodeToString(rule),
            savedAtIso = Instant.now().toString(),
            summary = GmailTriageSchemas.formatRuleSummary(rule)
        )
        records.add(0, record)
        persistToDisk()
        record
    }

    fun saveAction(action: TriageActionPayload, affectedCount: Int? = null): IpcRecordDto =
        synchronized(lock) {
            val nextIndex =
                records.count { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_ACTION } + 1
            val record = IpcRecordDto(
                id = "gml_act_%02d".format(nextIndex),
                shapeName = GmailTriageSchemas.SHAPE_TRIAGE_ACTION,
                payloadJson = AiHostContract.strictWireJson.encodeToString(action),
                savedAtIso = Instant.now().toString(),
                summary = GmailTriageSchemas.formatActionSummary(action, affectedCount)
            )
            records.add(0, record)
            persistToDisk()
            record
        }

    fun delete(recordId: String): Boolean = synchronized(lock) {
        val removed = records.removeAll { it.id == recordId }
        if (removed) persistToDisk()
        removed
    }

    fun query(request: IpcQueryRequestDto): IpcQueryResponseDto = synchronized(lock) {
        val filtered = records.filter { rec ->
            val shapeMatches = request.shapeName == null || rec.shapeName == request.shapeName
            val categoryMatches = request.category == null ||
                rec.payloadJson.contains("\"category\":\"${request.category}\"", ignoreCase = true)
            val monthMatches = request.monthPrefix == null ||
                rec.savedAtIso.startsWith(request.monthPrefix) ||
                rec.payloadJson.contains(request.monthPrefix)
            val keywordMatches = request.keyword.isNullOrBlank() ||
                rec.summary.contains(request.keyword, ignoreCase = true) ||
                rec.payloadJson.contains(request.keyword, ignoreCase = true)
            shapeMatches && categoryMatches && monthMatches && keywordMatches
        }

        val descriptor = buildString {
            append(request.shapeName ?: "all records")
            request.category?.let { append(" · category=$it") }
            request.keyword?.let { append(" · keyword='$it'") }
        }

        val plainAnswer = if (filtered.isEmpty()) {
            "No Gmail Triage records matched ($descriptor)."
        } else {
            val rulesCount = filtered.count { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_RULE }
            val actionsCount = filtered.count { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_ACTION }
            "Found ${filtered.size} Gmail Triage record(s): $rulesCount rule(s), $actionsCount action(s)."
        }

        IpcQueryResponseDto(
            queryDescriptor = descriptor,
            plainAnswer = plainAnswer,
            records = filtered
        )
    }

    private fun loadFromDisk() {
        if (!storageFile.exists()) {
            seedDefaults()
            persistToDisk()
            return
        }
        val decoded = runCatching {
            AiHostContract.strictWireJson.decodeFromString<List<IpcRecordDto>>(storageFile.readText())
        }.getOrNull()
        if (decoded != null) {
            records.clear()
            records.addAll(decoded)
        } else {
            seedDefaults()
            persistToDisk()
        }
    }

    private fun persistToDisk() {
        runCatching {
            storageFile.parentFile?.mkdirs()
            storageFile.writeText(AiHostContract.strictWireJson.encodeToString(records.toList()))
        }
    }

    private fun seedDefaults() {
        val defaults = listOf(
            TriageRulePayload(
                senderPattern = "substack.com",
                category = "newsletter",
                action = "move_to_label",
                targetLabel = "Newsletters",
                note = "Keep Substack digests out of primary inbox"
            ),
            TriageRulePayload(
                senderPattern = "mckinsey.com",
                category = "newsletter",
                action = "move_to_label",
                targetLabel = "Newsletters",
                note = "Route McKinsey research briefings to Newsletters"
            ),
            TriageRulePayload(
                senderPattern = "jobalerts-noreply@linkedin.com",
                category = "job_alert",
                action = "archive",
                note = "Archive daily LinkedIn job alert bursts"
            ),
            TriageRulePayload(
                senderPattern = "learn.mygreatlearning.com",
                category = "promotion",
                action = "archive",
                note = "Archive Great Learning sales/fee-waiver marketing emails"
            ),
            TriageRulePayload(
                senderPattern = "from:no-reply@mygreatlearning.com subject:(\"Daily notification summary\" OR \"Referral\" OR \"Referrals\" OR \"Double the rewards\" OR \"AI Pulse\" OR \"Hackathon\" OR \"Christmas Cheer\" OR \"Global Analytics Summit\" OR \"Last Chance\")",
                category = "promotion",
                action = "archive",
                note = "Archive non-essential Great Learning digests and promos without touching DBA course/payment emails"
            ),
            TriageRulePayload(
                senderPattern = "from:mygreatlearning.com (\"Online class\" OR \"Mentored Learning\" OR \"Program Office\" OR \"Final reminder\" OR \"Reminder - start\" OR \"Assessment update\" OR \"Support Request\" OR \"Learning Content is Live\" OR \"ePortfolio\" OR payment OR invoice OR receipt OR installment OR tuition OR billing OR enrollment OR DBA)",
                category = "other",
                action = "move_to_label",
                targetLabel = "DBA / Great Learning",
                note = "Allowlist for important Great Learning DBA course, support, and payment updates"
            )
        )
        defaults.forEachIndexed { idx, rule ->
            records += IpcRecordDto(
                id = "gml_rule_%02d".format(idx + 1),
                shapeName = GmailTriageSchemas.SHAPE_TRIAGE_RULE,
                payloadJson = AiHostContract.strictWireJson.encodeToString(rule),
                savedAtIso = Instant.now().toString(),
                summary = GmailTriageSchemas.formatRuleSummary(rule)
            )
        }
    }

    companion object {
        @Volatile
        private var instance: TriageStore? = null

        fun getInstance(context: Context): TriageStore =
            instance ?: synchronized(this) {
                instance ?: TriageStore(File(context.applicationContext.filesDir, "gmail_triage_records.json"))
                    .also { instance = it }
            }
    }
}
