package com.flykpicks.android

import android.app.Application
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.flykpicks.android.service.ImpressionBatcher
import com.stripe.android.PaymentConfiguration
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FlykPicksApp : Application(), SingletonImageLoader.Factory {

    /** Built on first image load, not at startup. */
    @Inject lateinit var imageLoader: Lazy<ImageLoader>

    @Inject lateinit var impressionBatcher: Lazy<ImpressionBatcher>

    override fun onCreate() {
        super.onCreate()
        if (AppConfig.stripePublishableKey.isNotBlank()) {
            PaymentConfiguration.init(this, AppConfig.stripePublishableKey)
        } else {
            Log.w(TAG, "flyk.stripePublishableKey is not set; payment flows are unavailable.")
        }
        // Impressions waiting when the app leaves the screen are sent then, since the process may
        // not come back (iOS flushes on `.background`). This fires after the visible screen has
        // stopped, so the rows it was showing have been recorded.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                impressionBatcher.get().flush()
            }
        })
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    private companion object {
        const val TAG = "FlykPicksApp"
    }
}
