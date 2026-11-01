package com.flykpicks.android.ui.screens.security

import com.flykpicks.android.testing.CHANGE_PASSWORD_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.authService
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.securityService
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.screens.security.PasswordRule.State.MET
import com.flykpicks.android.ui.screens.security.PasswordRule.State.PENDING
import com.flykpicks.android.ui.screens.security.PasswordRule.State.VIOLATED
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChangePasswordViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val toasts = ToastStore(appScope)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply {
            signIn()
            tokenStore.saveTrust("trust-1", "2027-01-01T00:00:00Z")
        }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun viewModel() = ChangePasswordViewModel(securityService(net), authService(net), toasts)

    private fun List<PasswordRule>.states() = associate { it.label to it.state }

    @Test
    fun theChecklist_judgesOnlyWhatHasBeenTyped() {
        assertEquals(
            mapOf(
                "At least 8 characters" to PENDING, "Contains uppercase letter" to PENDING, "Contains lowercase letter" to PENDING,
                "Contains a number" to PENDING, "Passwords match" to PENDING,
            ),
            passwordRules("", "", "").states(),
        )
        assertEquals(
            mapOf(
                "At least 8 characters" to VIOLATED, "Contains uppercase letter" to VIOLATED, "Contains lowercase letter" to MET,
                "Contains a number" to VIOLATED, "Passwords match" to VIOLATED,
            ),
            passwordRules("old", "abc", "abd").states(),
        )
        assertTrue(passwordRules("old", "Abcdefg1", "Abcdefg1").all { it.state == MET })
    }

    @Test
    fun reusingTheCurrentPassword_isRefused() {
        val rules = passwordRules("Abcdefg1", "Abcdefg1", "Abcdefg1")
        assertEquals(VIOLATED, rules.states()["Must differ from current password"])
        assertFalse(passwordRules("old", "Abcdefg1", "Abcdefg1").any { it.label == "Must differ from current password" })
    }

    @Test
    fun submitting_needsTheCurrentPassword_andEveryRuleMet() {
        val viewModel = viewModel()
        viewModel.newPassword = "Abcdefg1"
        viewModel.confirmPassword = "Abcdefg1"
        assertFalse(viewModel.canSubmit)

        viewModel.currentPassword = "Old-pass1"
        assertTrue(viewModel.canSubmit)

        viewModel.confirmPassword = "Abcdefg2"
        assertFalse(viewModel.canSubmit)
        runBlocking { viewModel.submit().join() }
        assertTrue(routes.requestsTo(CHANGE_PASSWORD_PATH).isEmpty())
    }

    @Test
    fun anAcceptedChange_forgetsThisDevicesTrust_saysSo_andCloses() {
        val viewModel = viewModel()
        routes.on(CHANGE_PASSWORD_PATH, json("""{"userID":"user-1"}"""))
        viewModel.currentPassword = "Old-pass1"
        viewModel.newPassword = "Abcdefg1"
        viewModel.confirmPassword = "Abcdefg1"

        runBlocking { viewModel.submit().join() }

        assertEquals("""{"oldPassword":"Old-pass1","newPassword":"Abcdefg1"}""", routes.bodyOf(CHANGE_PASSWORD_PATH))
        assertTrue(viewModel.isDone)
        assertNull(net.tokenStore.trustToken())
        assertEquals("access-1", net.tokenStore.accessToken())
        assertEquals(ToastMessage("Password changed successfully"), toasts.current.value)
    }

    @Test
    fun aRefusal_showsTheServersReason_andKeepsEverything() {
        val viewModel = viewModel()
        routes.on(CHANGE_PASSWORD_PATH, errorJson(400, "password_breached", "This password has appeared in a data breach. Choose a different one."))
        viewModel.currentPassword = "Old-pass1"
        viewModel.newPassword = "Password1"
        viewModel.confirmPassword = "Password1"

        runBlocking { viewModel.submit().join() }

        assertEquals("This password has appeared in a data breach. Choose a different one.", viewModel.errorMessage)
        assertFalse(viewModel.isDone)
        assertFalse(viewModel.isSubmitting)
        assertEquals("trust-1", net.tokenStore.trustToken())
    }
}
