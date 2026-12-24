package com.flykpicks.android.testing

import com.flykpicks.android.service.AuthService
import com.flykpicks.android.service.SecurityService
import kotlinx.coroutines.Dispatchers
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

const val MFA_STATUS_PATH = "v1/users/me/mfa"
const val SMS_ENROLL_PATH = "v1/users/me/mfa/sms/enroll"
const val SMS_VERIFY_PATH = "v1/users/me/mfa/sms/verify"
const val SMS_RESEND_PATH = "v1/users/me/mfa/sms/resend"
const val TOTP_ENROLL_PATH = "v1/users/me/mfa/totp/enroll"
const val TOTP_VERIFY_PATH = "v1/users/me/mfa/totp/verify"
const val TOTP_REGENERATE_PATH = "v1/users/me/mfa/totp/regenerate"
const val BACKUP_CODES_PATH = "v1/users/me/mfa/backup-codes/regenerate"
const val EMAIL_ENROLL_PATH = "v1/users/me/mfa/email/enroll"
const val EMAIL_VERIFY_PATH = "v1/users/me/mfa/email/verify"
const val EMAIL_RESEND_PATH = "v1/users/me/mfa/email/resend"
const val MFA_PRIMARY_PATH = "v1/users/me/mfa/primary"
const val CHANGE_PASSWORD_PATH = "v1/users/changePassword"
const val DELETE_ACCOUNT_PATH = "v1/users/delete"
const val SESSIONS_PATH = "v1/users/me/sessions"
const val TRUSTED_DEVICES_PATH = "v1/users/me/trusted-devices"

fun disablePath(method: String) = "v1/users/me/mfa/$method/disable"

/**
 * `GET v1/users/me/mfa`: [enabled] methods are on, [off] ones were enrolled once and are off.
 * [primary] is the method the user chose for sign-in, on or off.
 */
fun mfaStatusJson(vararg enabled: String, off: List<String> = emptyList(), backupCodesRemaining: Int? = 8, primary: String? = null): String {
    val methods = enabled.map { """{"type":"$it","enabled":true,"primary":${it == primary},"enrolledAt":"2026-01-01T00:00:00Z"}""" } +
        off.map { """{"type":"$it","enabled":false,"primary":${it == primary},"enrolledAt":"2026-01-01T00:00:00Z"}""" }
    return """{"methods":[${methods.joinToString(",")}],"backupCodesRemaining":${backupCodesRemaining ?: "null"}}"""
}

const val TOTP_SECRET_JSON = """{"secret":"JBSWY3DPEHPK3PXP","qrCodeUri":"otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP"}"""

fun backupCodesJson(vararg codes: String = arrayOf("AAAA-1111", "BBBB-2222")) =
    """{"backupCodes":[${codes.joinToString(",") { "\"$it\"" }}]}"""

/** The backend's MFA rejections carry the bare code as their message. */
fun mfaRejection(status: Int, code: String) = json("""{"code":"$code","message":"$code"}""", status)

fun sessionJson(id: String, deviceId: String?, current: Boolean = false, name: String = "Device $id", lastActive: String? = "2026-10-07T20:00:00Z") =
    """{"id":"$id","deviceName":"$name","lastActive":${lastActive?.let { "\"$it\"" } ?: "null"},"current":$current,"deviceId":${deviceId?.let { "\"$it\"" } ?: "null"}}"""

fun trustedJson(deviceId: String, current: Boolean = false, name: String = "Device $deviceId", expiresAt: String? = "2026-11-06T20:00:00Z") =
    """{"deviceId":"$deviceId","deviceName":"$name","trustedAt":"2026-10-07T20:00:00Z","lastUsedAt":"2026-10-07T20:00:00Z","expiresAt":${expiresAt?.let { "\"$it\"" } ?: "null"},"current":$current}"""

fun listJson(vararg items: String) = "[${items.joinToString(",")}]"

fun securityService(net: TestNetwork) = SecurityService(net.api())

fun authService(net: TestNetwork) = AuthService(net.api(), net.tokenStore, net.device, Dispatchers.Unconfined)

/** A clock tests move by hand; starts at [FIXED_NOW]. */
class TestClock(var now: Instant = FIXED_NOW) : Clock() {
    fun advance(duration: Duration) {
        now += duration
    }

    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
}
