package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.AddressDTO
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.model.profile.PaymentMethodDTO
import com.flykpicks.android.store.AddressesState
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** The wallet, addresses and membership screens over fixed state. Their logic is in the JVM tests. */
class CommerceScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private val visa = PaymentMethodDTO("pm_1", "visa", "4242", 4, 2028, isDefault = true)
    private val mastercard = PaymentMethodDTO("pm_2", "mastercard", "4444", 11, 2027, isDefault = false)

    private fun showWallet(methods: List<PaymentMethodDTO>, canAddCards: Boolean = true) {
        compose.setContent {
            FlykPicksTheme {
                Column {
                    PaymentWalletContent(
                        methods = methods, isLoading = false, loadError = null, canAddCards = canAddCards,
                        isPreparingCard = false, addCardError = null,
                        onRetry = {}, onAddCard = { calls += "add" },
                        onSetDefault = { calls += "default ${it.id}" }, onRemove = { calls += "remove ${it.id}" },
                    )
                }
            }
        }
    }

    @Test
    fun theWallet_listsCards_withTheirActions() {
        showWallet(listOf(visa, mastercard))

        compose.onNodeWithText("Visa  •••• 4242").assertIsDisplayed()
        compose.onNodeWithText("Expires 04/28").assertIsDisplayed()
        compose.onNodeWithText("Default").assertIsDisplayed()
        compose.onNodeWithContentDescription("Actions for Mastercard ending 4444").performClick()
        compose.onNodeWithText("Set as Default").performClick()
        compose.onNodeWithContentDescription("Actions for Visa ending 4242").performClick()
        compose.onNodeWithText("Set as Default").assertDoesNotExist()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Add Card").performClick()

        assertEquals(listOf("default pm_2", "remove pm_1", "add"), calls)
    }

    @Test
    fun anEmptyWallet_withoutAStripeKey_saysSo() {
        showWallet(emptyList(), canAddCards = false)

        compose.onNodeWithText("No saved payment methods").assertIsDisplayed()
        compose.onNodeWithText("Adding cards isn't available in this build.").assertIsDisplayed()
        compose.onNodeWithText("Add Card").performClick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun addresses_openToEdit_andTheirMenuRemoves() {
        val home = AddressDTO("a1", "Ada Lovelace", "1 Main St", "Apt 4", "Springfield", "IL", "62701", "US", isDefault = true)
        compose.setContent {
            FlykPicksTheme {
                Column {
                    AddressListContent(
                        state = AddressesState(addresses = listOf(home), hasLoaded = true),
                        onRetry = {}, onAdd = { calls += "add" }, onEdit = { calls += "edit ${it.id}" },
                        onSetDefault = {}, onRemove = { calls += "remove ${it.id}" },
                    )
                }
            }
        }

        compose.onNodeWithText("1 Main St, Apt 4, Springfield, IL, 62701, US").assertIsDisplayed()
        compose.onNodeWithText("Ada Lovelace").performClick()
        compose.onNodeWithContentDescription("Actions for Ada Lovelace, 1 Main St").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Add Address").performClick()

        assertEquals(listOf("edit a1", "remove a1", "add"), calls)
    }

    private fun showMembership(membership: MembershipDTO) {
        Locale.setDefault(Locale.US)
        compose.setContent {
            FlykPicksTheme {
                MembershipContent(
                    membership = membership, changingTo = null, isCanceling = false, actionError = null,
                    onChangePlan = { calls += "change $it" }, onCancel = { calls += "cancel" }, onDismissError = {},
                )
            }
        }
    }

    @Test
    fun aPaidPlan_showsItsRenewal_andCanBeChangedOrCanceled() {
        showMembership(MembershipDTO("premium", 9.99, "2026-11-15", isCanceled = false))

        compose.onNodeWithText("Renews Nov 15, 2026").assertIsDisplayed()
        compose.onNodeWithText("Current Plan").assertExists()
        compose.onNodeWithText("Upgrade").performScrollTo().performClick()
        compose.onNodeWithText("Cancel Membership").performScrollTo().performClick()

        assertEquals(listOf("change ${MembershipTier.VIP}", "cancel"), calls)
    }

    @Test
    fun aCanceledPlan_showsWhenItEnds_andCanResume() {
        showMembership(MembershipDTO("premium", 9.99, "2026-11-15", isCanceled = true))

        compose.onNodeWithText("Canceled").assertIsDisplayed()
        compose.onNodeWithText("Ends Nov 15, 2026").assertIsDisplayed()
        compose.onNodeWithText("Cancel Membership").assertDoesNotExist()
        compose.onNodeWithText("Resume Plan").performScrollTo().performClick()

        assertEquals(listOf("change ${MembershipTier.PREMIUM}"), calls)
    }
}
