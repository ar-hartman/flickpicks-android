package com.flykpicks.android.testing

import com.flykpicks.android.image.AvatarPhotoEncoder
import com.flykpicks.android.image.EncodedAvatar
import com.flykpicks.android.service.MembershipService
import com.flykpicks.android.service.ProfileService
import com.flykpicks.android.store.ProfileCache
import com.flykpicks.android.store.ProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

const val PROFILE_PATH = "v1/users/me"
const val MEMBERSHIP_PATH = "v1/users/me/membership"
const val AVATAR_PATH = "v1/users/me/avatar"

/** A `UserProfileDTO`. */
fun profileJson(
    userId: String = "user-1",
    firstName: String = "Ada",
    lastName: String = "Lovelace",
    displayName: String = "ada",
    avatarUrl: String? = null,
    publicNameSource: String = "FIRST_NAME",
) = """
{
  "userId": "$userId", "firstName": "$firstName", "lastName": "$lastName", "displayName": "$displayName",
  "email": "$userId@example.com", "avatarUrl": ${avatarUrl?.let { "\"$it\"" } ?: "null"},
  "roles": ["USER"], "createdAt": "2026-01-02T03:04:05Z", "publicNameSource": "$publicNameSource"
}
"""

fun membershipJson(tier: String = "PREMIUM") = """{"tier":"$tier","price":9.99,"renewalDate":null,"canceled":false}"""

class InMemoryProfileCache(var json: String? = null) : ProfileCache {
    override fun read(): String? = json
    override fun write(json: String) {
        this.json = json
    }

    override fun clear() {
        json = null
    }
}

/** Returns [bytes] for any photo, or throws [failure]. Records what it was asked to encode. */
class FakeAvatarEncoder(
    private val bytes: ByteArray = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01),
    var failure: Exception? = null,
) : AvatarPhotoEncoder {
    val encoded = mutableListOf<String>()

    override suspend fun encode(photoUri: String): EncodedAvatar {
        encoded += photoUri
        failure?.let { throw it }
        return EncodedAvatar(bytes, "image/jpeg")
    }
}

fun profileStore(net: TestNetwork, scope: CoroutineScope, cache: ProfileCache = InMemoryProfileCache()) = ProfileStore(
    ProfileService(net.api()),
    MembershipService(net.api()),
    cache,
    net.tokenStore,
    net.moshi,
    Dispatchers.Unconfined,
    scope,
)
