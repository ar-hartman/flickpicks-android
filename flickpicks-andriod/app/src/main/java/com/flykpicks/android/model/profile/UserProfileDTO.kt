package com.flykpicks.android.model.profile

import com.flykpicks.android.api.UserFacingError
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/** Unknown values decode as [DISPLAY_NAME] (see `ApiClient.moshi`). */
enum class PublicNameSource(val label: String) {
    @Json(name = "DISPLAY_NAME") DISPLAY_NAME("Display Name"),
    @Json(name = "FIRST_NAME") FIRST_NAME("First Name"),
}

@JsonClass(generateAdapter = true)
data class UserProfileDTO(
    val userId: String,
    val firstName: String,
    val lastName: String,
    val displayName: String,
    val email: String,
    val avatarUrl: String?,
    val roles: List<String>,
    val createdAt: String,
    val publicNameSource: PublicNameSource,
) {
    val publicName: String
        get() = when (publicNameSource) {
            PublicNameSource.DISPLAY_NAME -> displayName
            PublicNameSource.FIRST_NAME -> firstName
        }
}

/** PATCH body; null fields are omitted so only changed fields are sent. */
@JsonClass(generateAdapter = true)
data class UpdateProfileRequest(
    val firstName: String? = null,
    val lastName: String? = null,
    val displayName: String? = null,
    val publicNameSource: PublicNameSource? = null,
)

/**
 * The server answers `PUT /v1/users/me/avatar` with the whole profile; like iOS, only the new
 * URL is read from it.
 */
@JsonClass(generateAdapter = true)
data class AvatarUploadResponse(val avatarUrl: String)

/** Why a profile edit was refused (`PATCH /v1/users/me`). */
sealed class ProfileError(detail: String) : Exception(detail), UserFacingError {
    /** 409 `display_name_taken`: someone else has it, compared ignoring case. */
    data object DisplayNameTaken : ProfileError("display_name_taken") {
        override val userMessage get() = "That display name is already taken."
    }

    /** 400 `display_name_invalid`. The server's message states its rules. */
    data class InvalidDisplayName(val serverMessage: String?) : ProfileError("display_name_invalid") {
        override val userMessage
            get() = serverMessage ?: "Display names are 2–30 characters: letters, numbers, spaces, and . _ -"
    }

    /** 400 `first_name_invalid` (backend SEC-06). The server's message states its rules. */
    data class InvalidFirstName(val serverMessage: String?) : ProfileError("first_name_invalid") {
        override val userMessage get() = serverMessage ?: personNameRules("First name")
    }

    /** 400 `last_name_invalid` (backend SEC-06). */
    data class InvalidLastName(val serverMessage: String?) : ProfileError("last_name_invalid") {
        override val userMessage get() = serverMessage ?: personNameRules("Last name")
    }
}

private fun personNameRules(label: String) =
    "$label must be at most 50 characters, include a letter, and use only letters, spaces, apostrophes, hyphens and periods"
