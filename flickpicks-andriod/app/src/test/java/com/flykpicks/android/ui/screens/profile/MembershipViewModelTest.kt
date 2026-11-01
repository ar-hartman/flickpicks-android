package com.flykpicks.android.ui.screens.profile

import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.store.ProfileStore
import com.flykpicks.android.testing.MEMBERSHIP_CANCEL_PATH
import com.flykpicks.android.testing.MEMBERSHIP_CHANGE_PATH
import com.flykpicks.android.testing.MEMBERSHIP_PATH
import com.flykpicks.android.testing.PROFILE_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.planJson
import com.flykpicks.android.testing.profileJson
import com.flykpicks.android.testing.profileStore
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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

/** The Membership screen's plan changes, through the ProfileStore the header reads. */
@OptIn(ExperimentalCoroutinesApi::class)
class MembershipViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var store: ProfileStore
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        store = profileStore(net, appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    private fun open(plan: String = planJson("premium")): MembershipViewModel {
        routes.on(MEMBERSHIP_PATH, json(plan))
        return MembershipViewModel(store).also { eventually { !it.isLoading && store.state.value.membership != null } }
    }

    private val tier get() = store.state.value.membership?.membershipTier

    @Test
    fun opening_fetchesTheMembership_intoTheStoreTheHeaderReads() {
        open(planJson("standard"))
        assertEquals(MembershipTier.STANDARD, tier)
        assertEquals("2026-11-15", store.state.value.membership?.renewalDate)
    }

    @Test
    fun aFailedFetch_withNothingToShow_saysWhy() {
        routes.on(MEMBERSHIP_PATH, status(500))
        val vm = MembershipViewModel(store)
        eventually { !vm.isLoading }

        assertTrue(vm.loadError != null)
        assertNull(store.state.value.membership)
    }

    @Test
    fun changingPlan_sendsTheLowercaseTier_andTheHeaderFollows() {
        val vm = open()
        routes.on(MEMBERSHIP_CHANGE_PATH, json(planJson("vip")))

        vm.changePlan(MembershipTier.VIP).await()

        assertEquals("""{"newTier":"vip"}""", routes.bodyOf(MEMBERSHIP_CHANGE_PATH))
        assertEquals(MembershipTier.VIP, tier)
        assertNull(vm.changingTo)
    }

    @Test
    fun aRefusedChange_saysWhy_andShowsThePlanAsTheServerHasIt() {
        val vm = open()
        routes.on(MEMBERSHIP_CHANGE_PATH, errorJson(400, "invalid_request", "Invalid tier: vip"))
        routes.on(MEMBERSHIP_PATH, json(planJson("standard")))

        vm.changePlan(MembershipTier.VIP).await()

        assertEquals("That tier isn't available right now.", vm.actionError)
        assertEquals(MembershipTier.STANDARD, tier)
        vm.dismissError()
        assertNull(vm.actionError)
    }

    @Test
    fun theCurrentPlan_isntSentAgain_unlessCanceled_whenItResumes() {
        val vm = open(planJson("premium"))
        assertNull(vm.changePlan(MembershipTier.PREMIUM))

        routes.on(MEMBERSHIP_PATH, json(planJson("premium", canceled = true)))
        vm.load().await()
        routes.on(MEMBERSHIP_CHANGE_PATH, json(planJson("premium")))
        vm.changePlan(MembershipTier.PREMIUM).await()

        assertEquals("""{"newTier":"premium"}""", routes.bodyOf(MEMBERSHIP_CHANGE_PATH))
        assertFalse(checkNotNull(store.state.value.membership).isCanceled)
    }

    @Test
    fun cancelling_asksFirst_thenFetchesThePlanItLeaves() {
        val vm = open()
        routes.on(MEMBERSHIP_CANCEL_PATH, status(204))
        routes.on(MEMBERSHIP_PATH, json(planJson("premium", canceled = true)))

        assertNull("not without confirming", vm.confirmCancel())
        vm.askToCancel()
        assertTrue(vm.isConfirmingCancel)
        vm.confirmCancel().await()

        assertEquals("POST", routes.requestsTo(MEMBERSHIP_CANCEL_PATH).single().method)
        assertTrue(checkNotNull(store.state.value.membership).isCanceled)
        assertFalse(vm.isCanceling)
    }

    @Test
    fun cancellingTwice_saysItsAlreadyCanceled() {
        val vm = open()
        routes.on(MEMBERSHIP_CANCEL_PATH, errorJson(409, "conflict", "Membership is already canceled"))

        vm.askToCancel()
        vm.confirmCancel().await()

        assertEquals("Your membership is already canceled.", vm.actionError)
    }

    @Test
    fun aProfileLoadStartedBeforeAChange_cantPutTheOldPlanBack() = runBlocking {
        open(planJson("premium"))
        routes.on(PROFILE_PATH, json(profileJson()))
        val held = routes.hold(MEMBERSHIP_PATH)
        routes.on(MEMBERSHIP_PATH, json(planJson("premium")))
        val load = launch(Dispatchers.Default) { store.load() }
        routes.awaitRequests(MEMBERSHIP_PATH, 2)

        routes.on(MEMBERSHIP_CHANGE_PATH, json(planJson("vip")))
        store.changePlan(MembershipTier.VIP)
        held.countDown()
        load.join()

        assertEquals(MembershipTier.VIP, tier)
    }

    @Test
    fun theButtonSaysUpgrade_onlyForAHigherTier() {
        assertEquals("Upgrade", changePlanLabel(MembershipTier.STANDARD, MembershipTier.VIP))
        assertEquals("Change Plan", changePlanLabel(MembershipTier.VIP, MembershipTier.FREE))
        assertEquals("Select", changePlanLabel(null, MembershipTier.FREE))
    }
}
