package com.flykpicks.android.ui.screens.insights

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.flykpicks.android.model.profile.CollectionInsightsResponse
import com.flykpicks.android.model.profile.EditionCount
import com.flykpicks.android.model.profile.FormatCount
import com.flykpicks.android.model.profile.FranchiseProgress
import com.flykpicks.android.model.profile.InsightsPending
import com.flykpicks.android.model.profile.InsightsValue
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.SellerReviewDTO
import com.flykpicks.android.model.profile.ThemeProgress
import com.flykpicks.android.model.profile.ThemeTitle
import com.flykpicks.android.model.profile.ValuableCopy
import com.flykpicks.android.push.NotificationPermission
import com.flykpicks.android.store.NotificationPreferencesState
import com.flykpicks.android.ui.screens.profile.NotificationsContent
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Notifications, the Seller Dashboard and Collection Insights over fixed state. Their logic is in the JVM tests. */
class AccountExtrasScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
    }

    private fun notifications(pushEnabled: Boolean, permission: NotificationPermission?, testMessage: String? = null) {
        compose.setContent {
            FlykPicksTheme {
                Column {
                    NotificationsContent(
                        state = NotificationPreferencesState(
                            pushEnabled = pushEnabled,
                            categories = listOf(
                                NotificationCategoryDTO("LIBRARY_REMINDERS", push = true, email = false),
                                NotificationCategoryDTO("PROMOTIONS", push = false, email = false),
                            ),
                            hasLoaded = true,
                        ),
                        permission = permission,
                        isSendingTest = false,
                        testMessage = testMessage,
                        onRetry = {},
                        onChange = { flag, on -> calls += "$flag $on" },
                        onAllowNotifications = { calls += "allow" },
                        onOpenSettings = { calls += "settings" },
                        onSendTest = { calls += "test" },
                    )
                }
            }
        }
    }

    @Test
    fun notifications_theMasterSwitchIsPushEnabled_andKeepsTheCategoriesChoices() {
        notifications(pushEnabled = false, permission = NotificationPermission.ALLOWED)

        compose.onNodeWithText("Push Notifications").assertIsOff()
        compose.onNodeWithText("No push notifications are sent while this is off. Your choices below are kept.").assertIsDisplayed()
        compose.onNodeWithText("This Device".uppercase()).assertDoesNotExist()
        // Library Reminders' push is kept on, greyed out while the master is off.
        compose.onAllNodesWithText("Push")[0].assertIsOn().assertIsNotEnabled()
        compose.onAllNodesWithText("Email")[0].assertIsEnabled()
        compose.onNodeWithText("Push Notifications").performClick()

        assertEquals(listOf("Master true"), calls)
    }

    @Test
    fun notifications_eachSwitchSendsItsOwnFlag_andPromotionsSaysWhatItSends() {
        notifications(pushEnabled = true, permission = NotificationPermission.ALLOWED)

        compose.onNodeWithText("No push notifications are sent while this is off. Your choices below are kept.").assertDoesNotExist()
        compose.onNodeWithText("News and offers from us. Off unless you turn it on, and you can turn it off here at any time.").assertIsDisplayed()
        compose.onAllNodesWithText("Push")[1].performClick()
        compose.onAllNodesWithText("Email")[0].performClick()

        assertEquals(listOf("Push(category=PROMOTIONS) true", "Email(category=LIBRARY_REMINDERS) true"), calls)
    }

    @Test
    fun notifications_offerTheSystemPrompt_orAndroidsSettings_andTheTestPush() {
        notifications(pushEnabled = true, permission = NotificationPermission.NOT_ASKED)
        compose.onNodeWithText("Allow notifications so this device can show the ones you choose below.").assertIsDisplayed()
        compose.onNodeWithText("Allow Notifications").performClick()
        compose.onNodeWithText("Sends a notification to this device, whatever the switches above say.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Send Test Notification").performClick()

        assertEquals(listOf("allow", "test"), calls)
    }

    @Test
    fun notifications_turnedOffForTheApp_openAndroidsSettings_andTheTestSaysWhatCameBack() {
        notifications(pushEnabled = true, permission = NotificationPermission.BLOCKED, testMessage = "Sent. It should arrive in a few seconds.")
        compose.onNodeWithText("Notifications are turned off for this app in Android Settings, so none can be shown.").assertIsDisplayed()
        compose.onNodeWithText("Open Settings").performClick()
        compose.onNodeWithText("Sent. It should arrive in a few seconds.").performScrollTo().assertIsDisplayed()

        assertEquals(listOf("settings"), calls)
    }

    @Test
    fun theDashboard_showsItsNumbers_andReviews() {
        compose.setContent {
            FlykPicksTheme {
                SellerDashboardContent(
                    SellerDashboardDTO(
                        totalSales = 34, activeListings = 12, averageRating = 0.0, revenue = 847.5, revenuePeriod = "last_30_days",
                        recentReviews = listOf(SellerReviewDTO("r1", null, 4, "Fast shipping!", "2026-05-19")),
                    ),
                )
            }
        }

        compose.onNodeWithText("34").assertIsDisplayed()
        compose.onNodeWithText("—").assertIsDisplayed()
        compose.onNodeWithText("$847.50").assertIsDisplayed()
        compose.onNodeWithText("Revenue · 30 days").assertIsDisplayed()
        compose.onNodeWithText("A buyer").assertIsDisplayed()
        compose.onNodeWithContentDescription("4 out of 5 stars").assertIsDisplayed()
        compose.onNodeWithText("May 19, 2026").assertIsDisplayed()
    }

    @Test
    fun insights_showTheCountsThemesAndFranchises_andOpenAMissingTitle() {
        val opened = mutableListOf<String>()
        val ownedOpened = mutableListOf<String>()
        compose.setContent {
            FlykPicksTheme {
                CollectionInsightsContent(
                    CollectionInsightsResponse(
                        titles = 24, movies = 20, series = 4, items = 30,
                        value = InsightsValue(appraisedItems = 2, total = 41.5),
                        formats = listOf(FormatCount("BLURAY", 18), FormatCount("UNKNOWN", 12)),
                        editions = listOf(EditionCount("STEELBOOK", 2)),
                        themes = listOf(
                            ThemeProgress(
                                "t1", "Core Disney animated films", "The canon", 2, 60, false, emptyList(),
                                listOf(ThemeTitle(408, "movie", "fp-snow", "Snow White", "1"), ThemeTitle(10895, "movie", null, "Pinocchio", "2")),
                            ),
                            ThemeProgress("t2", "Classic horror", null, 3, null, false),
                        ),
                        franchises = listOf(FranchiseProgress(1575, "Alien Collection", 1, null, false)),
                        mostValuable = listOf(ValuableCopy("fp-thing", "The Thing", null, "BLURAY", "UNKNOWN", 29.99)),
                        pending = InsightsPending(0, 1),
                    ),
                    editionLabels = mapOf("STEELBOOK" to "Steelbook"),
                    onOpenTitle = { opened += it },
                    onOpenOwnedTitle = { ownedOpened += it },
                )
            }
        }

        compose.onNodeWithText("$41.50").assertIsDisplayed()
        compose.onNodeWithText("Value of 2 items appraised").assertIsDisplayed()
        compose.onNodeWithText("2 of 60").assertIsDisplayed()
        compose.onNodeWithText("3 titles").assertIsDisplayed()
        compose.onNodeWithText("Missing · 58").performClick()
        compose.onNodeWithText("#1 · Snow White").performClick()
        assertEquals(listOf("fp-snow"), opened)
        // Not in the catalog yet: named, but nothing to open.
        compose.onNodeWithText("#2 · Pinocchio").performClick()
        assertEquals(listOf("fp-snow"), opened)
        compose.onNodeWithText("and 56 more").assertIsDisplayed()
        compose.onNodeWithText("1 owned · counting the rest").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not sure").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Steelbook").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Blu-Ray · Condition not sure").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$29.99").assertIsDisplayed()
        // A most-valuable copy is owned, so it opens the library's title screen (user, 2026-12-24).
        compose.onNodeWithText("The Thing").performClick()
        assertEquals(listOf("fp-thing"), ownedOpened)
        assertEquals("not the catalog's screen", listOf("fp-snow"), opened)
    }
}
