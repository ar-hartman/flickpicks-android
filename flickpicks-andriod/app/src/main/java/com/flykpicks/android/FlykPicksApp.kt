package com.flykpicks.android

import android.app.Application
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.flykpicks.android.api.TelemetrySession
import com.flykpicks.android.push.PushChannels
import com.flykpicks.android.push.PushRegistrar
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

    @Inject lateinit var telemetrySession: TelemetrySession

    @Inject lateinit var pushRegistrar: PushRegistrar

    override fun onCreate() {
        super.onCreate()
        // Push (CLI-50): the categories' channels exist before any notification needs one, and a
        // signed-in launch tells the server this install's token (EP-084).
        PushChannels.ensure(this, PushChannels.SENT)
        pushRegistrar.appLaunched()
        if (AppConfig.stripePublishableKey.isNotBlank()) {
            PaymentConfiguration.init(this, AppConfig.stripePublishableKey)
        } else {
            Log.w(TAG, "flyk.stripePublishableKey is not set; payment flows are unavailable.")
        }
        // Impressions waiting when the app leaves the screen are sent then, since the process may
        // not come back (iOS flushes on `.background`). This fires after the visible screen has
        // stopped, so the rows it was showing have been recorded. A long enough absence starts a
        // new telemetry session on the way back (DEC-20).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                telemetrySession.onForeground()
            }

            override fun onStop(owner: LifecycleOwner) {
                impressionBatcher.get().flush()
                telemetrySession.onBackground()
            }
        })
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    private companion object {
        const val TAG = "FlykPicksApp"
    }
}
