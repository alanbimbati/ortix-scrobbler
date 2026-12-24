package com.arn.scrobble.utils

import com.arn.scrobble.VariantStuffInterface
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

private val lastReviewPromptTimeFile
    get() =
        AndroidStuff.applicationContext.noBackupFilesDir
            .resolve("last_review_prompt_time.txt")
actual val VariantStuff: VariantStuffInterface = AndroidExtrasVariantStuff(
    scope = Stuff.appScope,
    lastReviewPromptTimeFile = { lastReviewPromptTimeFile },
    receipt = flow { emitAll(Stuff.receiptFlow) },
    openInBrowser = PlatformStuff::openInBrowser,
)