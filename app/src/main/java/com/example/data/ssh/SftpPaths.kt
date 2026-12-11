package com.example.data.ssh

/** Joins a remote directory and entry name with exactly one separator. */
fun joinRemotePath(dir: String, name: String): String =
    if (dir.endsWith("/")) "$dir$name" else "$dir/$name"

/** Last path segment of a local path; empty for the filesystem root. */
fun localPathName(path: String): String = path.trimEnd('/').substringAfterLast('/')

/** Parent of an absolute local path, or null for the filesystem root and bare names. */
fun localParentPath(path: String): String? {
    val trimmed = path.trimEnd('/')
    val idx = trimmed.lastIndexOf('/')
    return when {
        idx < 0 -> null
        idx == 0 -> "/"
        else -> trimmed.substring(0, idx)
    }
}
