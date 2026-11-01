package com.flykpicks.android.store

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.model.profile.UserProfileDTO
import com.flykpicks.android.service.IoDispatcher
import com.flykpicks.android.service.MembershipService
import com.flykpicks.android.service.ProfileService
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Blueprint §9.5. */
data class ProfileState(
    val profile: UserProfileDTO? = null,
    val membership: MembershipDTO? = null,
    val isLoading: Boolean = false,
    /** Set when the last load failed and there is no profile to show, not even a cached one. */
    val errorMessage: String? = null,
)

/** Where the last profile is kept between launches. */
interface ProfileCache {
    fun read(): String?
    fun write(json: String)
    fun clear()
}

class SharedPreferencesProfileCache @Inject constructor(@ApplicationContext context: Context) : ProfileCache {
    private val prefs = context.getSharedPreferences("profile", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString(KEY, null)
    override fun write(json: String) = prefs.edit { putString(KEY, json) }
    override fun clear() = prefs.edit { remove(KEY) }

    private companion object {
        // iOS UserDefaults key.
        const val KEY = "cached_user_profile"
    }
}

/**
 * The signed-in user's profile and membership (blueprint §9.5, iOS `ProfileStore`), app-wide so
 * the Profile tab and the screens it leads to share them.
 *
 * The profile is cached so it shows at once on the next launch. The cache belongs to one
 * account: a copy whose user id isn't the session's is ignored, and a change of session deletes
 * it. iOS keeps one copy for whoever signed in last (ios-gaps.md G21). Membership isn't cached,
 * as on iOS. The Membership screen changes it through here, so the header's tier follows at once
 * (iOS's screen keeps its own copy, and the header shows the old plan until Profile reloads).
 *
 * Requests run in the application scope, so a screen that goes away mid-request can't drop the
 * server's answer.
 */
@Singleton
class ProfileStore @Inject constructor(
    private val profileService: ProfileService,
    private val membershipService: MembershipService,
    private val cache: ProfileCache,
    private val tokenStore: TokenStore,
    moshi: Moshi,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private val adapter = moshi.adapter(UserProfileDTO::class.java)

    private val _state = MutableStateFlow(ProfileState())
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    // Guarded by `lock`.
    private val lock = Any()

    /** Counts [reset]s. A result that belongs to an earlier session is dropped. */
    private var session = 0

    /** Counts profiles an edit brought back. A load that started before the latest one holds an older profile. */
    private var revision = 0

    /** The same for memberships a plan change or refresh brought back. */
    private var membershipRevision = 0
    private var loadJob: Job? = null

    /**
     * Fetches the profile and membership in parallel, starting from the cached profile if nothing
     * is showing yet. A failure keeps what is showing; [ProfileState.errorMessage] is set only when
     * there is no profile at all. Callers arriving while a load is in flight wait for it.
     */
    suspend fun load() {
        val job = synchronized(lock) {
            loadJob?.takeIf { it.isActive } ?: run {
                val startedIn = session
                scope.launch { performLoad(startedIn) }.also { loadJob = it }
            }
        }
        job.join()
    }

    private suspend fun performLoad(session: Int) {
        val (revision, membershipRevision) = synchronized(lock) {
            if (session != this.session) return
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            this.revision to this.membershipRevision
        }
        restoreCache(session)
        val (profile, membership) = coroutineScope {
            val profile = async { attempt { profileService.fetchProfile() } }
            val membership = async { attempt { membershipService.fetchMembership() } }
            profile.await() to membership.await()
        }
        membership.exceptionOrNull()?.let { Log.w(TAG, "Membership fetch failed", it) }
        synchronized(lock) {
            if (session != this.session) return
            val fetched = profile.getOrNull()?.takeIf { revision == this.revision }
            val fetchedMembership = membership.getOrNull()?.takeIf { membershipRevision == this.membershipRevision }
            if (fetched != null) writeCache(fetched)
            _state.update { current ->
                val shown = fetched ?: current.profile
                current.copy(
                    profile = shown,
                    membership = fetchedMembership ?: current.membership,
                    isLoading = false,
                    errorMessage = if (shown == null) profile.exceptionOrNull()?.userFacingMessage else null,
                )
            }
        }
    }

    /** Only the fields given are sent. Throws what the server refused, e.g. a taken display name. */
    suspend fun updateProfile(
        firstName: String? = null,
        lastName: String? = null,
        displayName: String? = null,
        publicNameSource: PublicNameSource? = null,
    ) {
        mutate(
            request = { profileService.updateProfile(firstName, lastName, displayName, publicNameSource) },
            apply = { _, updated -> updated },
        )
    }

    /** [imageData] must be JPEG or PNG, at most 5 MB (see `AvatarPhotoEncoder`). */
    suspend fun uploadAvatar(imageData: ByteArray, mimeType: String) {
        mutate(
            request = { profileService.uploadAvatar(imageData, mimeType) },
            apply = { current, url -> current?.copy(avatarUrl = url) },
        )
    }

    suspend fun removeAvatar() {
        mutate(
            request = { profileService.removeAvatar() },
            apply = { current, _ -> current?.copy(avatarUrl = null) },
        )
    }

    /** Fetches the membership alone (the Membership screen, each time it shows). Throws on failure. */
    suspend fun refreshMembership() {
        changeMembership { membershipService.fetchMembership() }
    }

    /** Switches plan; the server answers with the new membership, which the header shows at once. */
    suspend fun changePlan(tier: MembershipTier) {
        changeMembership { membershipService.changePlan(tier) }
    }

    /** Cancels the paid plan, then fetches the membership it leaves. */
    suspend fun cancelMembership() {
        changeMembership {
            membershipService.cancelMembership()
            membershipService.fetchMembership()
        }
    }

    override fun reset() {
        synchronized(lock) {
            session++
            loadJob?.cancel()
            loadJob = null
            _state.value = ProfileState()
            cache.clear()
        }
    }

    /** Sends [request], then shows the profile [apply] makes of its answer, unless the session has changed hands. */
    private suspend fun <T> mutate(request: suspend () -> T, apply: (UserProfileDTO?, T) -> UserProfileDTO?) {
        scope.async {
            val session = synchronized(lock) { session }
            val answer = request()
            synchronized(lock) {
                if (session != this@ProfileStore.session) return@async
                revision++
                val profile = apply(_state.value.profile, answer) ?: return@async
                writeCache(profile)
                _state.update { it.copy(profile = profile, errorMessage = null) }
            }
        }.await()
    }

    /** Shows the membership [request] answers with, unless the session has changed hands. Throws its failure. */
    private suspend fun changeMembership(request: suspend () -> MembershipDTO) {
        scope.async {
            val session = synchronized(lock) { session }
            val membership = request()
            synchronized(lock) {
                if (session != this@ProfileStore.session) return@async
                membershipRevision++
                _state.update { it.copy(membership = membership) }
            }
        }.await()
    }

    private suspend fun restoreCache(session: Int) {
        if (_state.value.profile != null) return
        val cached = withContext(io) {
            val json = cache.read() ?: return@withContext null
            val userId = tokenStore.userId() ?: return@withContext null
            decode(json)?.takeIf { it.userId == userId }
        } ?: return
        synchronized(lock) {
            if (session != this.session || _state.value.profile != null) return
            _state.update { it.copy(profile = cached) }
        }
    }

    /** Call with [lock] held. */
    private fun writeCache(profile: UserProfileDTO) {
        cache.write(adapter.toJson(profile))
    }

    private fun decode(json: String): UserProfileDTO? =
        try {
            adapter.fromJson(json)
        } catch (e: Exception) {
            null
        }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private companion object {
        const val TAG = "ProfileStore"
    }
}
