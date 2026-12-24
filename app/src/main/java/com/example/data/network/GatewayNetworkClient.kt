package com.example.data.network

/**
 * Result of checking or executing a local on-device web-bridge operation.
 * All external VPS and Telegram Bot API HTTP endpoints have been removed.
 */
data class EndpointCheckResult(
    val service: String,
    val host: String,
    val ok: Boolean,
    val httpStatus: Int?,
    val latencyMs: Long,
    val summary: String,
    val detail: String,
    val needsRussianCaHint: Boolean = false
)

