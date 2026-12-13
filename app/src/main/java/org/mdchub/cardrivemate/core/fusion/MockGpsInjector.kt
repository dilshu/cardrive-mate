package org.mdchub.cardrivemate.core.fusion

interface MockGpsInjector {
    val statusText: String
    fun setEnabled(enabled: Boolean)
    fun inject(result: FusionResult)
    fun release()
}
