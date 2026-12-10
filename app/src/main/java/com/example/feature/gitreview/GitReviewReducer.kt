package com.example.feature.gitreview

object GitReviewReducer {
    fun reduce(state: GitReviewState, event: GitReviewEvent): GitReviewState = when (event) {
        GitReviewEvent.Refresh -> state.copy(loading = true, error = null)
        GitReviewEvent.Loaded -> state.copy(loading = false, error = null)
        is GitReviewEvent.Failed -> state.copy(loading = false, error = event.message)
    }
}
