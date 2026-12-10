package com.example.feature.gitreview

data class GitReviewState(val loading: Boolean = false, val error: String? = null)

data class GitReviewSnapshot(
    val status: List<GitStatusEntry> = emptyList(),
    val diff: List<GitDiffFile> = emptyList(),
)

sealed interface GitReviewEvent {
    data object Refresh : GitReviewEvent
    data object Loaded : GitReviewEvent
    data class Failed(val message: String) : GitReviewEvent
}
