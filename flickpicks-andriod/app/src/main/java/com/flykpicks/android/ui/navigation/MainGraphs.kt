package com.flykpicks.android.ui.navigation

import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.ui.navigation.NavRoutes.Companion.ARG_ID
import com.flykpicks.android.ui.navigation.NavRoutes.Companion.ARG_ORDER_ID
import com.flykpicks.android.ui.navigation.NavRoutes.Companion.ARG_SEASON
import com.flykpicks.android.ui.screens.library.LibraryItemDetailScreen
import com.flykpicks.android.ui.screens.library.LibraryItemDetailViewModel
import com.flykpicks.android.ui.screens.library.LibraryScreen
import com.flykpicks.android.ui.screens.library.PreviouslyOwnedScreen
import com.flykpicks.android.ui.screens.insights.CollectionInsightsScreen
import com.flykpicks.android.ui.screens.insights.SellerDashboardScreen
import com.flykpicks.android.ui.screens.library.TVSeasonDetailScreen
import com.flykpicks.android.ui.screens.orders.DisputeDetailScreen
import com.flykpicks.android.ui.screens.orders.DisputeListScreen
import com.flykpicks.android.ui.screens.orders.FileDisputeScreen
import com.flykpicks.android.ui.screens.orders.OrderDetailScreen
import com.flykpicks.android.ui.screens.orders.OrderHistoryScreen
import com.flykpicks.android.ui.screens.profile.AddressFormScreen
import com.flykpicks.android.ui.screens.profile.AddressListScreen
import com.flykpicks.android.ui.screens.profile.HelpSupportScreen
import com.flykpicks.android.ui.screens.profile.MembershipScreen
import com.flykpicks.android.ui.screens.profile.NotificationsScreen
import com.flykpicks.android.ui.screens.profile.PaymentWalletScreen
import com.flykpicks.android.ui.screens.profile.ProfileScreen
import com.flykpicks.android.ui.screens.security.ChangePasswordScreen
import com.flykpicks.android.ui.screens.security.DevicesScreen
import com.flykpicks.android.ui.screens.security.MFASetupScreen
import com.flykpicks.android.ui.screens.security.SecurityScreen
import com.flykpicks.android.ui.screens.search.SearchItemDetailScreen
import com.flykpicks.android.ui.screens.search.SearchScreen

/** The Library tab (blueprint §10.7, iOS `LibraryView` and the screens it pushes). */
fun NavGraphBuilder.libraryGraph(nav: NavController) {
    navigation(startDestination = MainTab.Library.startRoute, route = MainTab.Library.graphRoute) {
        composable(NavRoutes.Library.route) { entry ->
            LibraryScreen(
                viewModel = hiltViewModel(),
                onOpenTitle = { titleId -> nav.navigateFrom(entry, NavRoutes.LibraryDetail.build(titleId)) },
                onOpenPreviouslyOwned = { nav.navigateFrom(entry, NavRoutes.PreviouslyOwned.route) },
            )
        }
        composable(NavRoutes.PreviouslyOwned.route) { entry ->
            PreviouslyOwnedScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
        }
        composable(NavRoutes.LibraryDetail.route) { entry ->
            val viewModel: LibraryItemDetailViewModel = hiltViewModel()
            LibraryItemDetailScreen(
                viewModel = viewModel,
                onBack = { nav.popFrom(entry) },
                onOpenSeason = { season -> nav.navigateFrom(entry, NavRoutes.TVSeasonDetail.build(viewModel.titleId, season)) },
            )
        }
        composable(
            NavRoutes.TVSeasonDetail.route,
            arguments = listOf(navArgument(ARG_SEASON) { type = NavType.IntType }),
        ) { entry ->
            // A season is always pushed from its title's screen and works on that screen's
            // ViewModel (the seasons it fetched), so the lookup is by the entry beneath.
            val titleEntry = remember(entry) { nav.getBackStackEntry(NavRoutes.LibraryDetail.route) }
            TVSeasonDetailScreen(
                viewModel = hiltViewModel(titleEntry),
                seasonNumber = checkNotNull(entry.arguments).getInt(ARG_SEASON),
                onBack = { nav.popFrom(entry) },
            )
        }
    }
}

// A screen stays composed while it animates out, so its buttons can still be tapped and its
// effects can still fire after it has left the top of the stack. These act only for the screen
// that is on top: a double tap can't push twice or pop two screens.

private fun NavController.navigateFrom(entry: NavBackStackEntry, route: String) {
    if (currentBackStackEntry?.id == entry.id) navigate(route)
}

private fun NavController.popFrom(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

/**
 * The Discover tab (blueprint §10.5–10.6, iOS `SearchView` and the detail it pushes). The barcode
 * scanner is a sheet over the Discover screen, not a destination: like iOS's, it covers the tab bar.
 */
fun NavGraphBuilder.searchGraph(nav: NavController) {
    navigation(startDestination = MainTab.Search.startRoute, route = MainTab.Search.graphRoute) {
        composable(NavRoutes.Search.route) { entry ->
            SearchScreen(
                viewModel = hiltViewModel(),
                barcodeViewModel = hiltViewModel(),
                onOpenTitle = { item, source -> nav.navigateFrom(entry, NavRoutes.SearchDetail.build(item.flyksId, source)) },
            )
        }
        composable(NavRoutes.SearchDetail.route) { entry ->
            SearchItemDetailScreen(
                viewModel = hiltViewModel(),
                // Its own scan sheet: the disc form a scan's add opens when the barcode is gone (CLI-62).
                barcodeViewModel = hiltViewModel(),
                onBack = { nav.popFrom(entry) },
                onOpenScanned = { item -> nav.navigateFrom(entry, NavRoutes.SearchDetail.build(item.flyksId, FlykSource.SEARCH_BARCODE)) },
            )
        }
    }
}

/** The Profile tab (blueprint §10.8, iOS `ProfileView` and the screens it pushes). */
fun NavGraphBuilder.profileGraph(nav: NavController, onLogout: () -> Unit) {
    navigation(startDestination = MainTab.Profile.startRoute, route = MainTab.Profile.graphRoute) {
        composable(NavRoutes.Profile.route) { entry ->
            ProfileScreen(
                viewModel = hiltViewModel(),
                onOpen = { route -> nav.navigateFrom(entry, route) },
                onLogout = onLogout,
            )
        }
        composable(NavRoutes.HelpSupport.route) { entry ->
            HelpSupportScreen(onBack = { nav.popFrom(entry) })
        }
        securityScreens(nav)
        accountScreens(nav)
        orderScreens(nav)
        insightScreens(nav)
    }
}

/** Privacy & Security and the screens it pushes (blueprint §10.9–10.12, iOS `SecurityView`). */
private fun NavGraphBuilder.securityScreens(nav: NavController) {
    composable(NavRoutes.Security.route) { entry ->
        SecurityScreen(
            viewModel = hiltViewModel(),
            onOpen = { route -> nav.navigateFrom(entry, route) },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(NavRoutes.ChangePassword.route) { entry ->
        ChangePasswordScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.MFASetup.route) { entry ->
        MFASetupScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.ActiveSessions.route) { entry ->
        DevicesScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
}

/**
 * Orders & Rentals and Disputes (blueprint §10.18–10.21, iOS `OrderHistoryView`, `DisputeListView`).
 * Filing a dispute replaces File a Dispute with the new dispute, so Back returns to where it was
 * filed from.
 */
fun NavGraphBuilder.orderScreens(nav: NavController) {
    composable(NavRoutes.OrderHistory.route) { entry ->
        OrderHistoryScreen(
            viewModel = hiltViewModel(),
            onOpen = { id -> nav.navigateFrom(entry, NavRoutes.OrderDetail.build(id)) },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(NavRoutes.OrderDetail.route) { entry ->
        OrderDetailScreen(
            viewModel = hiltViewModel(),
            onFileDispute = { id -> nav.navigateFrom(entry, NavRoutes.FileDispute.build(id)) },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(NavRoutes.DisputeList.route) { entry ->
        DisputeListScreen(
            viewModel = hiltViewModel(),
            onOpen = { id -> nav.navigateFrom(entry, NavRoutes.DisputeDetail.build(id)) },
            onFileDispute = { nav.navigateFrom(entry, NavRoutes.FileDispute.build()) },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(
        NavRoutes.FileDispute.route,
        arguments = listOf(navArgument(ARG_ORDER_ID) { type = NavType.StringType; nullable = true; defaultValue = null }),
    ) { entry ->
        FileDisputeScreen(
            viewModel = hiltViewModel(),
            onFiled = { id ->
                if (nav.currentBackStackEntry?.id == entry.id) {
                    nav.navigate(NavRoutes.DisputeDetail.build(id)) { popUpTo(entry.destination.id) { inclusive = true } }
                }
            },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(NavRoutes.DisputeDetail.route) { entry ->
        DisputeDetailScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
}

/** Notifications, the wallet, addresses and membership (blueprint §10.13–10.17). */
fun NavGraphBuilder.accountScreens(nav: NavController) {
    composable(NavRoutes.Notifications.route) { entry ->
        NotificationsScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.PaymentWallet.route) { entry ->
        PaymentWalletScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.AddressList.route) { entry ->
        AddressListScreen(
            viewModel = hiltViewModel(),
            onOpen = { id -> nav.navigateFrom(entry, NavRoutes.AddressForm.build(id)) },
            onBack = { nav.popFrom(entry) },
        )
    }
    composable(
        NavRoutes.AddressForm.route,
        arguments = listOf(navArgument(ARG_ID) { type = NavType.StringType; nullable = true; defaultValue = null }),
    ) { entry ->
        AddressFormScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.Membership.route) { entry ->
        MembershipScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
}

/** Seller Dashboard and Collection Insights (blueprint §10.22–10.23). */
fun NavGraphBuilder.insightScreens(nav: NavController) {
    composable(NavRoutes.SellerDashboard.route) { entry ->
        SellerDashboardScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
    composable(NavRoutes.CollectionInsights.route) { entry ->
        CollectionInsightsScreen(
            viewModel = hiltViewModel(),
            onBack = { nav.popFrom(entry) },
            onOpenTitle = { flyksId -> nav.navigateFrom(entry, NavRoutes.ProfileTitleDetail.build(flyksId, FlykSource.COLLECTION_INSIGHTS)) },
            onOpenOwnedTitle = { titleId ->
                nav.navigateFrom(entry, NavRoutes.ProfileLibraryDetail.build(titleId, FlykSource.COLLECTION_INSIGHTS))
            },
        )
    }
    // The library's title screen and its season child, kept in this tab, for an owned title
    // opened here (user, 2026-12-24): its open counts as a library view.
    composable(NavRoutes.ProfileLibraryDetail.route) { entry ->
        val viewModel: LibraryItemDetailViewModel = hiltViewModel()
        LibraryItemDetailScreen(
            viewModel = viewModel,
            onBack = { nav.popFrom(entry) },
            onOpenSeason = { season ->
                val source = checkNotNull(entry.arguments?.getString(NavRoutes.ARG_SOURCE))
                nav.navigateFrom(entry, NavRoutes.ProfileTVSeasonDetail.build(viewModel.titleId, source, season))
            },
        )
    }
    composable(
        NavRoutes.ProfileTVSeasonDetail.route,
        arguments = listOf(navArgument(ARG_SEASON) { type = NavType.IntType }),
    ) { entry ->
        // As in the Library tab: the season works on its title screen's ViewModel.
        val titleEntry = remember(entry) { nav.getBackStackEntry(NavRoutes.ProfileLibraryDetail.route) }
        TVSeasonDetailScreen(
            viewModel = hiltViewModel(titleEntry),
            seasonNumber = checkNotNull(entry.arguments).getInt(ARG_SEASON),
            onBack = { nav.popFrom(entry) },
        )
    }
    // Discover's detail screen, kept in this tab. With nothing cached for the id, its first request
    // is the title's fetch, which is also the open the server counts (DEC-19).
    composable(NavRoutes.ProfileTitleDetail.route) { entry ->
        SearchItemDetailScreen(viewModel = hiltViewModel(), onBack = { nav.popFrom(entry) })
    }
}
