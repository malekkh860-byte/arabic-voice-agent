package com.malek.voiceagent.core

/** One bubble in the chat screen. */
data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val time: Long = System.currentTimeMillis(),
    val isError: Boolean = false
)

/** One line in the action log screen. */
data class LogEntry(
    val id: Long,
    val time: Long,
    val kind: String,
    val description: String,
    val ok: Boolean
)

/** A sensitive action that waits for the user's approval. */
data class PendingApproval(
    val title: String,
    val details: String,
    val actionLabel: String
)

const val APP_VERSION = "1.3.0"
const val ATTRIBUTION = "Made by Malek khallouf"
const val REPO_URL = "https://github.com/malekkh860-byte/arabic-voice-agent"
