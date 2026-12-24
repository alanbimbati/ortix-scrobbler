package com.arn.scrobble.billing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf


/**
 * Ortix Scrobbler (fork modificato, GPL-3.0): il server delle licenze dell'autore originale non
 * viene mai contattato e tutte le funzioni sono disponibili. Restano solo i link per sostenere
 * chi ha scritto Pano Scrobbler.
 */
class BillingRepository(
    override val scope: CoroutineScope,
    override val receipt: Flow<Pair<String?, String?>>,
    private val openInBrowser: (url: String) -> Unit,
) : BaseBillingRepository() {

    override val licenseState = MutableStateFlow(LicenseState.VALID)
    override val formattedPrice = flowOf<String?>(null)
    override val purchaseMethods = listOf(
        PurchaseMethod(
            displayName = "Github Sponsors",
            displayDesc = "kawaiiDango, Pano Scrobbler",
            link = "https://github.com/sponsors/kawaiiDango?frequency=one-time"
        ),
        PurchaseMethod(
            displayName = "Ko-fi",
            displayDesc = "kawaiiDango, Pano Scrobbler",
            link = "https://ko-fi.com/kawaiiDango"
        ),
    )

    override val isNonPlay = true

    override fun initBillingClient() = Unit
    override fun startDataSourceConnections() = Unit
    override fun endDataSourceConnections() = Unit
    override suspend fun queryPurchasesAsync() = Unit
    override suspend fun checkAndStoreLicense(receipt: String) = Unit
    override suspend fun githubOauthFlow() = Unit

    override fun launchBillingFlow(purchaseMethod: PurchaseMethod, activity: Any?) {
        purchaseMethod.link?.let { openInBrowser(it) }
    }
}
