package com.flykpicks.android.service

import com.flykpicks.android.BuildConfig
import com.flykpicks.android.api.endpoints.FeatureFlagApi
import com.flykpicks.android.api.endpoints.ImpressionsPayload
import com.flykpicks.android.api.endpoints.ImpressionsRow
import com.flykpicks.android.api.endpoints.InsightsApi
import com.flykpicks.android.api.endpoints.NotificationsApi
import com.flykpicks.android.api.endpoints.PushDevicesApi
import com.flykpicks.android.api.endpoints.TelemetryApi
import com.flykpicks.android.model.profile.CollectionInsightsResponse
import com.flykpicks.android.model.profile.NotificationPreferencesDTO
import com.flykpicks.android.model.profile.PushDeviceDTO
import com.flykpicks.android.model.profile.PushTestResultDTO
import com.flykpicks.android.model.profile.ReferralDTO
import com.flykpicks.android.model.profile.RegisterPushDeviceRequest
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.UpdateNotificationPreferenceRequest
import javax.inject.Inject
import javax.inject.Singleton

/** Backend EP-069/070: the account's notification switches. */
@Singleton
class NotificationSettingsService @Inject constructor(private val api: NotificationsApi) {

    suspend fun fetchPreferences(): NotificationPreferencesDTO = api.fetchPreferences()

    /** Sends only the fields set in [change]; the server leaves the rest as they are. */
    suspend fun update(change: UpdateNotificationPreferenceRequest): NotificationPreferencesDTO =
        api.updatePreference(change)
}

/**
 * EP-084 and EP-087 (DEC-11): handing this install's FCM token to the server, and the test push.
 *
 * An install belongs to the session that registered it, and pushes stop when that session ends.
 * So signing out needs no call here, and every sign-in registers again (`PushRegistrar` does both).
 */
@Singleton
class PushDeviceService @Inject constructor(private val api: PushDevicesApi) {

    suspend fun register(token: String): PushDeviceDTO =
        api.register(RegisterPushDeviceRequest(platform = "ANDROID", token = token, appVersion = BuildConfig.VERSION_NAME))

    /**
     * Sends a test notification to this session's installs, whatever the preferences say. Once
     * per 30 seconds per account: more is a 429 `rate_limited`.
     */
    suspend fun sendTest(): PushTestResultDTO = api.sendTest()
}

@Singleton
class FeatureFlagService @Inject constructor(private val api: FeatureFlagApi) {
    suspend fun fetchFlags(): Map<String, Boolean> = api.fetchFlags().flags
}

/** Seller dashboard, collection insights and referral info. */
@Singleton
class AccountInsightsService @Inject constructor(private val api: InsightsApi) {
    suspend fun fetchSellerDashboard(): SellerDashboardDTO = api.sellerDashboard()

    /** EP-088: the server's counts of the caller's library (CLI-38). */
    suspend fun fetchCollectionInsights(): CollectionInsightsResponse = api.collectionInsights()

    /** Not on the backend; unused until it is. */
    suspend fun fetchReferralInfo(): ReferralDTO = api.referral()
}

@Singleton
class TelemetryService @Inject constructor(private val api: TelemetryApi) {
    /**
     * Throws `ApiError.Http(404)` when the server flag is off; the batcher must handle it. [session]
     * is the `X-Flyk-Session` the rows were seen in.
     */
    suspend fun postImpressions(session: String, rows: List<ImpressionsRow>) =
        api.postImpressions(session, ImpressionsPayload(rows))
}
