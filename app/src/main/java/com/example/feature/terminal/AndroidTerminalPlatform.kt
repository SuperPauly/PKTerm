package com.example.feature.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** [TerminalPlatform] backed by an Android [Context] (an Activity, so share/open can start activities). */
internal class AndroidTerminalPlatform(private val context: Context) : TerminalPlatform {
    private val clipboard: ClipboardManager?
        get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    override fun setClipboardText(label: String, text: String) {
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun readClipboardText(): String =
        clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()

    override fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    override fun shareText(text: String, chooserTitle: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
    }

    override fun openUri(uri: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.let {}
    }
}
