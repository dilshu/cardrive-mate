package org.mdchub.cardrivemate.core.fusion

import android.content.Context

object MockGpsInjectorFactory {
    fun create(context: Context): MockGpsInjector = object : MockGpsInjector {
        override val statusText: String = "Banking-Safe APK (Mock GPS not compiled)"
        override fun setEnabled(enabled: Boolean) = Unit
        override fun inject(result: FusionResult) = Unit
        override fun release() = Unit
    }
}
