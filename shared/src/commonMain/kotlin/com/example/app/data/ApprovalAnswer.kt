package com.example.app.data

import com.example.app.platform.PickedFile

/**
 * A person's decision on an approval as the decision block produced it — `approved` / `rejected`,
 * the text, the picked option of a structured request, and files picked on the device (a voice
 * note is one of them: an audio file the server turns into text for the agent). Uploading the
 * files is [AgentizApi.answerApproval]'s job, not the screen's.
 */
data class ApprovalAnswer(
    val decision: String,
    val comment: String? = null,
    val option: String? = null,
    val files: List<PickedFile> = emptyList(),
)
