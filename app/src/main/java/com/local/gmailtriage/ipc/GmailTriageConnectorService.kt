package com.local.gmailtriage.ipc

import com.aihost.contract.AiHostContract
import com.aihost.contract.BaseAiHostConnectorService
import com.aihost.contract.ConnectorManifestDto
import com.aihost.contract.IpcQueryRequestDto
import com.aihost.contract.IpcQueryResponseDto
import com.aihost.contract.IpcWriteResultDto
import com.local.gmailtriage.BuildConfig
import com.local.gmailtriage.data.TriageStore
import com.local.gmailtriage.gmail.GmailApiClient
import com.local.gmailtriage.gmail.GmailAuthSession
import com.local.gmailtriage.schema.GmailTriageSchemas
import com.local.gmailtriage.schema.TriageActionPayload
import com.local.gmailtriage.schema.TriageRulePayload

/**
 * Bound Android Service discovered by AI Host via ACTION_CONNECT_APP.
 * BaseAiHostConnectorService verifies the AI Host APK signing certificate SHA-256
 * before forwarding any manifest, query, insert, or delete call.
 */
class GmailTriageConnectorService : BaseAiHostConnectorService() {

    private val store: TriageStore by lazy { TriageStore.getInstance(applicationContext) }
    private val gmailApi: GmailApiClient by lazy { GmailApiClient() }

    override val trustedHostCertSha256: String
        get() = BuildConfig.TRUSTED_AI_HOST_CERT_SHA256

    override fun buildManifest(): ConnectorManifestDto = GmailTriageSchemas.buildManifest()

    override fun handleInsert(shapeName: String, payloadJson: String): IpcWriteResultDto {
        return when (shapeName) {
            GmailTriageSchemas.SHAPE_TRIAGE_RULE -> handleRuleInsert(payloadJson)
            GmailTriageSchemas.SHAPE_TRIAGE_ACTION -> handleActionInsert(payloadJson)
            else -> IpcWriteResultDto(
                ok = false,
                error = "Unknown shape '$shapeName' for ${GmailTriageSchemas.DISPLAY_NAME}."
            )
        }
    }

    override fun handleQuery(request: IpcQueryRequestDto): IpcQueryResponseDto =
        store.query(request)

    override fun handleDelete(recordId: String): Boolean =
        store.delete(recordId)

    private fun handleRuleInsert(payloadJson: String): IpcWriteResultDto {
        val rule = runCatching {
            AiHostContract.strictWireJson.decodeFromString<TriageRulePayload>(payloadJson)
        }.getOrElse { ex ->
            return IpcWriteResultDto(ok = false, error = "Invalid triage_rule JSON: ${ex.message}")
        }

        val errors = GmailTriageSchemas.validateRule(rule)
        if (errors.isNotEmpty()) {
            return IpcWriteResultDto(ok = false, error = errors.joinToString(" "))
        }

        val saved = store.saveRule(rule)
        return IpcWriteResultDto(
            ok = true,
            recordId = saved.id,
            summary = saved.summary
        )
    }

    private fun handleActionInsert(payloadJson: String): IpcWriteResultDto {
        val action = runCatching {
            AiHostContract.strictWireJson.decodeFromString<TriageActionPayload>(payloadJson)
        }.getOrElse { ex ->
            return IpcWriteResultDto(ok = false, error = "Invalid triage_action JSON: ${ex.message}")
        }

        val errors = GmailTriageSchemas.validateAction(action)
        if (errors.isNotEmpty()) {
            return IpcWriteResultDto(ok = false, error = errors.joinToString(" "))
        }

        val token = GmailAuthSession.getValidToken()
        if (token == null) {
            // Save as queued locally so the user can open Gmail Triage, sign in, and run it.
            val queued = store.saveAction(action, affectedCount = null)
            return IpcWriteResultDto(
                ok = true,
                recordId = queued.id,
                summary = "${queued.summary} (open Gmail Triage to authorize & run)"
            )
        }

        val execution = runCatching {
            gmailApi.executeTriageAction(token, action)
        }.getOrElse { ex ->
            return IpcWriteResultDto(
                ok = false,
                error = "Gmail API execution failed: ${ex.message}"
            )
        }

        val saved = store.saveAction(action, affectedCount = execution.modifiedCount)
        return IpcWriteResultDto(
            ok = true,
            recordId = saved.id,
            summary = saved.summary
        )
    }
}
