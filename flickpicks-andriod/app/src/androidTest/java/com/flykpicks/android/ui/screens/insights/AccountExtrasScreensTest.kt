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
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.SellerReviewDTO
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
    fun insights_showTheTotalsBreakdownsAndMostValuable() {
        compose.setContent {
            FlykPicksTheme {
                CollectionInsightsContent(
                    CollectionInsights(
                        totalItems = 30, totalValue = 2340.0, appraisedItems = 22,
                        formats = listOf(MediaFormat.BLURAY to 18, MediaFormat.DVD to 12),
                        genres = listOf("Drama" to 12),
                        mostValuable = listOf(ValuableCopy("t1", "Akira", null, MediaFormat.UHD_4K, ItemCondition.LIKE_NEW, 185.0)),
                    ),
                )
            }
        }

        compose.onNodeWithText("$2,340").assertIsDisplayed()
        compose.onNodeWithText("Estimated from the 22 of 30 items with an appraisal.").assertIsDisplayed()
        compose.onNodeWithText("Blu-Ray").assertIsDisplayed()
        compose.onNodeWithText("Akira").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$185 est.").assertIsDisplayed()
    }
}
