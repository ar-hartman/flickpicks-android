package com.flykpicks.android.ui.screens.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * "Forgot password?" is for people who can't sign in, so nothing a session brings (feature flags
 * need one) may gate it (CLI-42). It used to show only when the flag `accountRecoveryEnabled` was
 * on, a flag the server never defined.
 */
class LoginScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun forgotPassword_isAlwaysOffered_andOpensTheResetFlow() {
        var opened = 0
        compose.setContent {
            FlykPicksTheme {
                LoginContent(
                    email = "", onEmailChange = {}, password = "", onPasswordChange = {},
                    state = AuthUiState(),
                    onSubmit = {}, onCreateAccount = {}, onForgotPassword = { opened++ },
                )
            }
        }

        compose.onNodeWithText("Forgot password?").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }
}
