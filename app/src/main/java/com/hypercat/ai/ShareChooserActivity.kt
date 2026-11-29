package com.hypercat.ai

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Keeps the main chat Activity underneath the Android Sharesheet. Some OEM
 * Sharesheet implementations finish or fail to restore their direct caller
 * when Back is pressed; this proxy absorbs that result and then closes itself.
 */
class ShareChooserActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return

        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "分享对话" }
        if (text.isBlank()) {
            finish()
            return
        }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            startActivityForResult(Intent.createChooser(sendIntent, title), REQUEST_SHARE)
        }.onFailure {
            finish()
        }
    }

    @Deprecated("Deprecated in Android API, retained for chooser result compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SHARE) finish()
    }

    companion object {
        const val EXTRA_TEXT = "com.hypercat.ai.extra.SHARE_TEXT"
        const val EXTRA_TITLE = "com.hypercat.ai.extra.SHARE_TITLE"
        private const val REQUEST_SHARE = 0x4843
    }
}