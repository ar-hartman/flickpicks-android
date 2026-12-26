package com.flykpicks.android.api.endpoints

import com.flykpicks.android.api.TelemetryInterceptor
import com.flykpicks.android.model.profile.CollectionInsightsResponse
import com.flykpicks.android.model.profile.FeatureFlagsDTO
import com.flykpicks.android.model.profile.NotificationPreferencesDTO
import com.flykpicks.android.model.profile.PushDeviceDTO
import com.flykpicks.android.model.profile.PushTestResultDTO
import com.flykpicks.android.model.profile.ReferralDTO
import com.flykpicks.android.model.profile.RegisterPushDeviceRequest
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.UpdateNotificationPreferenceRequest
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST

interface NotificationsApi {
    @GET("v1/users/me/notification-preferences")
    suspend fun fetchPreferences(): NotificationPreferencesDTO

    @PATCH("v1/users/me/notification-preferences")
    suspend fun updatePreference(@Body body: UpdateNotificationPreferenceRequest): NotificationPreferencesDTO
}

/** EP-084 and EP-087 (DEC-11): this install's FCM token, and the test push. */
interface PushDevicesApi {
    @POST("v1/users/me/push-devices")
    suspend fun register(@Body body: RegisterPushDeviceRequest): PushDeviceDTO

    @POST("v1/users/me/push-devices/test")
    suspend fun sendTest(): PushTestResultDTO
}

interface FeatureFlagApi {
    /** Requires auth; before login the cached flags apply (plan Q4). */
    @GET("v1/feature-flags")
    suspend fun fetchFlags(): FeatureFlagsDTO
}

/** Seller dashboard, collection insights and referral (iOS `ServiceLocator`). Referral isn't on the backend. */
interface InsightsApi {
    @GET("v1/users/me/seller/dashboard")
    suspend fun sellerDashboard(): SellerDashboardDTO

    /** EP-088 (PROD-02, CLI-38). */
    @GET("v1/users/me/collection/insights")
    suspend fun collectionInsights(): CollectionInsightsResponse

    @GET("v1/users/me/referral")
    suspend fun referral(): ReferralDTO
}

interface TelemetryApi {
    /**
     * 404 means the server-side flag is off; callers stop batching for the session. [session] is
     * the one the rows were seen in, which can be older than the current one (DEC-20).
     */
    @POST("v1/telemetry/impressions")
    suspend fun postImpressions(@Header(TelemetryInterceptor.SESSION_HEADER) session: String, @Body body: ImpressionsPayload)
}

@JsonClass(generateAdapter = true)
data class ImpressionsPayload(val rows: List<ImpressionsRow>)

@JsonClass(generateAdapter = true)
data class ImpressionsRow(
    /** Stable across retries; the server dedupes on it. */
    val eventId: String,
    val source: String,
    /** When the row was seen. ISO-8601, second precision. */
    val clientTs: String,
    /** The row's titles in display order. The server keeps the first 20 and counts them all. */
    val itemIds: List<String>,
    /** 0-based index of the furthest title reached. */
    val scrollDepth: Int,
    val dwellMs: Int? = null,
)
