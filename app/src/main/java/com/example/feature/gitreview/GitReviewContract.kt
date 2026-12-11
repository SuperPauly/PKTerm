package com.example.feature.gitreview

data class GitReviewState(val loading: Boolean = false, val error: String? = null)

data class GitReviewSnapshot(
    val status: List<GitStatusEntry> = emptyList(),
    val diff: List<GitDiffFile> = emptyList(),
    val worktreeRoot: String = ".",
) {
    fun resolveEditorPath(path: String): String = when {
        path.isEmpty() -> worktreeRoot
        path.startsWith('/') -> path
        else -> "${worktreeRoot.trimEnd('/')}/$path"
    }
}

sealed interface GitReviewEvent {
    data object Refresh : GitReviewEvent
    data object Loaded : GitReviewEvent
    data class Failed(val message: String) : GitReviewEvent
}
