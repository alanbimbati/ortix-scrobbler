package com.arn.scrobble.utils

import com.arn.scrobble.VariantStuffInterface
import com.arn.scrobble.billing.BaseBillingRepository
import com.arn.scrobble.billing.BillingRepository
import com.arn.scrobble.review.BaseReviewPrompter
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

actual val VariantStuff = object : VariantStuffInterface {
    override val billingRepository: BaseBillingRepository = BillingRepository(
        scope = Stuff.appScope,
        receipt = flow { emitAll(Stuff.receiptFlow) },
        openInBrowser = PlatformStuff::openInBrowser,
    )

    override val reviewPrompter: BaseReviewPrompter = BaseReviewPrompter(
        lastCheckTime = flowOf(-1L),
        setLastCheckTime = { }
    )
}