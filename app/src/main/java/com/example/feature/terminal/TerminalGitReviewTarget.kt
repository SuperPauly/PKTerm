package com.example.feature.terminal

private const val TARGET_SEPARATOR = " \u2022 "

/** Directory the git review loads and the label shown for it. */
internal data class GitReviewTarget(val directory: String?, val label: String)

internal fun gitReviewTarget(tabTitle: String, currentDir: String?, contextCwd: String?): GitReviewTarget {
    val directory = currentDir ?: contextCwd
    val label = listOfNotNull(tabTitle, directory?.takeUnless(String::isBlank)).joinToString(TARGET_SEPARATOR)
    return GitReviewTarget(directory, label)
}
