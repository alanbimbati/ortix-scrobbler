package com.arn.scrobble.utils

import com.arn.scrobble.VariantStuffInterface
import com.arn.scrobble.billing.BaseBillingRepository
import com.arn.scrobble.billing.BillingRepository
import com.arn.scrobble.review.BaseReviewPrompter
import com.arn.scrobble.review.ReviewPrompter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File

class AndroidExtrasVariantStuff(
    scope: CoroutineScope,
    receipt: Flow<Pair<String?, String?>>,
    lastReviewPromptTimeFile: () -> File,
    openInBrowser: (url: String) -> Unit,
) : VariantStuffInterface {
    override val billingRepository: BaseBillingRepository = BillingRepository(
        scope,
        receipt,
        openInBrowser,
    )
    override val reviewPrompter: BaseReviewPrompter = ReviewPrompter(
        lastCheckTime = flow {
            val t = withContext(Dispatchers.IO) {
                lastReviewPromptTimeFile()
                    .takeIf { it.exists() }
                    ?.readText()
                    ?.toLongOrNull()
            } ?: -1L

            emit(t)
        },
        setLastCheckTime = { time ->
            withContext(Dispatchers.IO) {
                lastReviewPromptTimeFile()
                    .writeText(time.toString())
            }
        },
    )
}