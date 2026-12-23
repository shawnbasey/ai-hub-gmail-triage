package com.local.gmailtriage.schema

import com.aihost.contract.AiHostContract
import com.aihost.contract.ConnectorManifestDto
import com.aihost.contract.FieldSchemaDto
import com.aihost.contract.ShapeSchemaDto
import kotlinx.serialization.Serializable

@Serializable
data class TriageRulePayload(
    val senderPattern: String,
    val category: String,
    val action: String,
    val targetLabel: String? = null,
    val note: String? = null
)

@Serializable
data class TriageActionPayload(
    val matchQuery: String,
    val action: String,
    val targetLabel: String? = null,
    val maxMessages: Int,
    val executedDate: String,
    val reason: String? = null
)

object GmailTriageSchemas {
    const val APP_ID = "gmail_triage"
    const val DISPLAY_NAME = "Gmail Triage"
    const val TAGLINE = "On-device inbox triage rules and confirmed Gmail batch cleanup."

    const val SHAPE_TRIAGE_RULE = "triage_rule"
    const val SHAPE_TRIAGE_ACTION = "triage_action"

    val ALLOWED_CATEGORIES = listOf(
        "newsletter",
        "promotion",
        "job_alert",
        "social",
        "spam",
        "security",
        "other"
    )

    val ALLOWED_ACTIONS = listOf(
        "archive",
        "move_to_label",
        "mark_read",
        "trash"
    )

    private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun buildManifest(): ConnectorManifestDto = ConnectorManifestDto(
        protocolVersion = AiHostContract.PROTOCOL_VERSION,
        appId = APP_ID,
        displayName = DISPLAY_NAME,
        tagline = TAGLINE,
        schemas = listOf(
            ShapeSchemaDto(
                shapeName = SHAPE_TRIAGE_RULE,
                description = "Reusable sender or domain rule for triaging incoming Gmail messages",
                additionalProperties = false,
                fields = listOf(
                    FieldSchemaDto(
                        name = "senderPattern",
                        type = "string",
                        required = true,
                        anonymizationPolicy = "pseudonymize",
                        pseudonymPrefix = "SENDER"
                    ),
                    FieldSchemaDto(
                        name = "category",
                        type = "enum",
                        required = true,
                        allowedValues = ALLOWED_CATEGORIES,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "action",
                        type = "enum",
                        required = true,
                        allowedValues = ALLOWED_ACTIONS,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "targetLabel",
                        type = "string",
                        required = false,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "note",
                        type = "string",
                        required = false,
                        anonymizationPolicy = "redact_text"
                    )
                )
            ),
            ShapeSchemaDto(
                shapeName = SHAPE_TRIAGE_ACTION,
                description = "Confirmed Gmail batch triage action executed against matching messages",
                additionalProperties = false,
                fields = listOf(
                    FieldSchemaDto(
                        name = "matchQuery",
                        type = "string",
                        required = true,
                        anonymizationPolicy = "redact_text"
                    ),
                    FieldSchemaDto(
                        name = "action",
                        type = "enum",
                        required = true,
                        allowedValues = ALLOWED_ACTIONS,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "targetLabel",
                        type = "string",
                        required = false,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "maxMessages",
                        type = "number",
                        required = true,
                        minNumber = 1.0,
                        anonymizationPolicy = "keep"
                    ),
                    FieldSchemaDto(
                        name = "executedDate",
                        type = "date_iso",
                        required = true,
                        anonymizationPolicy = "bucket_date"
                    ),
                    FieldSchemaDto(
                        name = "reason",
                        type = "string",
                        required = false,
                        anonymizationPolicy = "redact_text"
                    )
                )
            )
        )
    )

    fun validateRule(payload: TriageRulePayload): List<String> {
        val errors = mutableListOf<String>()
        if (payload.senderPattern.isBlank()) errors += "senderPattern must not be blank."
        if (payload.category !in ALLOWED_CATEGORIES) {
            errors += "category '${payload.category}' must be one of ${ALLOWED_CATEGORIES.joinToString()}."
        }
        if (payload.action !in ALLOWED_ACTIONS) {
            errors += "action '${payload.action}' must be one of ${ALLOWED_ACTIONS.joinToString()}."
        }
        if (payload.action == "move_to_label" && payload.targetLabel.isNullOrBlank()) {
            errors += "targetLabel is required when action is 'move_to_label'."
        }
        return errors
    }

    fun validateAction(payload: TriageActionPayload): List<String> {
        val errors = mutableListOf<String>()
        if (payload.matchQuery.isBlank()) errors += "matchQuery must not be blank."
        if (payload.action !in ALLOWED_ACTIONS) {
            errors += "action '${payload.action}' must be one of ${ALLOWED_ACTIONS.joinToString()}."
        }
        if (payload.action == "move_to_label" && payload.targetLabel.isNullOrBlank()) {
            errors += "targetLabel is required when action is 'move_to_label'."
        }
        if (payload.maxMessages < 1 || payload.maxMessages > 500) {
            errors += "maxMessages must be between 1 and 500."
        }
        if (!ISO_DATE_REGEX.matches(payload.executedDate)) {
            errors += "executedDate must match YYYY-MM-DD."
        }
        return errors
    }

    fun formatRuleSummary(rule: TriageRulePayload): String = when (rule.action) {
        "move_to_label" -> "${rule.senderPattern} -> Move to '${rule.targetLabel}' (${rule.category})"
        "archive" -> "${rule.senderPattern} -> Archive (${rule.category})"
        "mark_read" -> "${rule.senderPattern} -> Mark read (${rule.category})"
        "trash" -> "${rule.senderPattern} -> Trash (${rule.category})"
        else -> "${rule.senderPattern} -> ${rule.action}"
    }

    fun formatActionSummary(action: TriageActionPayload, affectedCount: Int? = null): String {
        val countSuffix = if (affectedCount != null) " [$affectedCount affected]" else " [queued]"
        val verb = when (action.action) {
            "move_to_label" -> "Move to '${action.targetLabel}'"
            "archive" -> "Archive"
            "mark_read" -> "Mark read"
            "trash" -> "Trash"
            else -> action.action
        }
        return "$verb: ${action.matchQuery} (max ${action.maxMessages})$countSuffix"
    }
}
