package com.flykpicks.android.ui.screens.insights

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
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

    @Test
    fun notifications_switchByCategory_andTheMasterSwitchFollowsThem() {
        compose.setContent {
            FlykPicksTheme {
                Column {
                    NotificationsContent(
                        state = NotificationPreferencesState(
                            categories = listOf(
                                NotificationCategoryDTO("ORDER_UPDATES", push = false, email = true),
                                NotificationCategoryDTO("PROMOTIONS", push = false, email = false),
                            ),
                            hasLoaded = true,
                        ),
                        onRetry = {},
                        onPushForAll = { calls += "all $it" },
                        onPush = { category, on -> calls += "push ${category.category} $on" },
                        onEmail = { category, on -> calls += "email ${category.category} $on" },
                    )
                }
            }
        }

        compose.onNodeWithText("Push Notifications").assertIsOff()
        compose.onNodeWithText("Order Updates").assertIsDisplayed()
        compose.onNodeWithText("Push Notifications").performClick()

        assertEquals(listOf("all true"), calls)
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
