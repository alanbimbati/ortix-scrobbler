package com.arn.scrobble.billing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow


abstract class BaseBillingRepository {
    protected abstract val scope: CoroutineScope
    protected abstract val receipt: Flow<Pair<String?, String?>>
    abstract val formattedPrice: Flow<String?>
    protected val _licenseError = MutableSharedFlow<LicenseError>()
    val licenseError = _licenseError.asSharedFlow()
    abstract val purchaseMethods: List<PurchaseMethod>
    abstract val isNonPlay: Boolean
    abstract val licenseState: StateFlow<LicenseState>

    abstract fun initBillingClient()

    abstract fun startDataSourceConnections()
    abstract fun endDataSourceConnections()
    abstract suspend fun queryPurchasesAsync()
    abstract suspend fun checkAndStoreLicense(receipt: String)
    abstract fun launchBillingFlow(purchaseMethod: PurchaseMethod, activity: Any?)
    abstract suspend fun githubOauthFlow()
}