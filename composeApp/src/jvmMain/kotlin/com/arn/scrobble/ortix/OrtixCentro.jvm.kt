package com.arn.scrobble.ortix

// the Ortix app is for Android only
actual fun ortixCentroState(): CentroState? = null

actual fun ortixCentroFolder(): String? = null

actual fun ortixCentroRequest(activity: Any?, share: Boolean) = false
