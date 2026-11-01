package com.flykpicks.android.ui.screens.profile

import com.flykpicks.android.service.PaymentService
import com.flykpicks.android.testing.PAYMENT_METHODS_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SETUP_INTENT_PATH
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.cardJson
import com.flykpicks.android.testing.cardPath
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.listJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val STRIPE_DOWN = """{"code":"stripe_error","message":"stripe_error: Invalid API key provided"}"""

/** The Payment Wallet's cards and its add, default and remove flows, against the production stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentWalletViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val toasts = ToastStore(appScope)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    /** A wallet opened on [cards], its first load finished. */
    private fun open(vararg cards: String, canAddCards: Boolean = true): PaymentWalletViewModel {
        routes.on(PAYMENT_METHODS_PATH, json(listJson(*cards)))
        val vm = PaymentWalletViewModel(PaymentService(net.api()), toasts, canAddCards)
        eventually { !vm.isLoading }
        return vm
    }

    private val PaymentWalletViewModel.ids get() = methods.map { it.id }

    // MARK: Loading

    @Test
    fun opening_listsTheCards() {
        val vm = open(cardJson("pm_1", isDefault = true), cardJson("pm_2", last4 = "4444"))

        assertEquals(listOf("pm_1", "pm_2"), vm.ids)
        assertTrue(vm.methods[0].isDefault)
        assertEquals("04/28", vm.methods[0].displayExpiry)
        assertNull(vm.loadError)
    }

    @Test
    fun stripeFailing_saysPaymentsAreUnavailable_notStripesMessage() {
        routes.on(PAYMENT_METHODS_PATH, json(STRIPE_DOWN, 502))
        val vm = PaymentWalletViewModel(PaymentService(net.api()), toasts, canAddCards = true)
        eventually { !vm.isLoading }

        assertEquals("Payments temporarily unavailable — try again.", vm.loadError)
    }

    // MARK: Adding a card

    @Test
    fun addingACard_createsASetupIntent_forStripesSheet() {
        val vm = open()
        routes.on(SETUP_INTENT_PATH, json("""{"clientSecret":"seti_1_secret_abc"}""", 201))

        vm.addCard().await()

        assertEquals("POST", routes.requestsTo(SETUP_INTENT_PATH).single().method)
        assertEquals("seti_1_secret_abc", vm.pendingSetup)
        vm.onSetupPresented()
        assertNull(vm.pendingSetup)
    }

    @Test
    fun aSetupIntentStripeRefuses_saysPaymentsAreUnavailable_andOtherFailuresCantSave() {
        val vm = open()
        routes.on(SETUP_INTENT_PATH, json(STRIPE_DOWN, 502), status(500))

        vm.addCard().await()
        assertEquals("Payments temporarily unavailable — try again.", vm.addCardError)
        vm.addCard().await()
        assertEquals("Couldn't save card. Please try again.", vm.addCardError)
        assertNull(vm.pendingSetup)
    }

    @Test
    fun withoutAStripeKey_noCardCanBeAdded() {
        val vm = open(canAddCards = false)

        assertNull(vm.addCard())
        assertTrue(routes.requestsTo(SETUP_INTENT_PATH).isEmpty())
    }

    @Test
    fun aSavedCard_reloadsTheWallet_andSaysSo() {
        val vm = open()
        routes.on(PAYMENT_METHODS_PATH, json(listJson(cardJson("pm_new"))))

        vm.onSetupFinished(CardSetupOutcome.SAVED).await()

        assertEquals(listOf("pm_new"), vm.ids)
        assertEquals(ToastMessage("Card saved"), toasts.current.value)
    }

    @Test
    fun aFailedSheet_says_andACanceledOneDoesNothing() {
        val vm = open()

        assertNull(vm.onSetupFinished(CardSetupOutcome.CANCELED))
        assertNull(vm.addCardError)
        vm.onSetupFinished(CardSetupOutcome.FAILED)
        assertEquals("Couldn't save card. Please try again.", vm.addCardError)
    }

    // MARK: Changing cards

    @Test
    fun makingACardTheDefault_patchesIt_thenReloads() {
        val vm = open(cardJson("pm_1", isDefault = true), cardJson("pm_2"))
        routes.on(cardPath("pm_2") + "/default", status(204))
        routes.on(PAYMENT_METHODS_PATH, json(listJson(cardJson("pm_1"), cardJson("pm_2", isDefault = true))))

        vm.setDefault(vm.methods[1]).await()

        assertEquals("PATCH", routes.requestsTo(cardPath("pm_2") + "/default").single().method)
        assertTrue(vm.methods[1].isDefault)
    }

    @Test
    fun removingACard_asksFirst_thenTakesItOffAtOnce() {
        val vm = open(cardJson("pm_1"), cardJson("pm_2"))
        val held = routes.hold(cardPath("pm_1"))
        routes.on(cardPath("pm_1"), status(204))

        vm.askToRemove(vm.methods[0])
        assertEquals("pm_1", vm.confirmingRemoval?.id)
        val job = vm.confirmRemoval()

        assertNull(vm.confirmingRemoval)
        assertEquals(listOf("pm_2"), vm.ids)
        held.countDown()
        job.await()
        assertEquals("DELETE", routes.requestsTo(cardPath("pm_1")).single().method)
        assertEquals(listOf("pm_2"), vm.ids)
    }

    @Test
    fun aRemovalStripeRefuses_putsTheCardBack_andOffersToRetry() {
        val vm = open(cardJson("pm_1"), cardJson("pm_2"))
        routes.on(cardPath("pm_2"), json(STRIPE_DOWN, 502), status(204))
        vm.askToRemove(vm.methods[1])

        vm.confirmRemoval().await()

        assertEquals(listOf("pm_1", "pm_2"), vm.ids)
        assertEquals("Payments temporarily unavailable — try again.", vm.failure?.message)
        vm.retryFailure().await()
        assertNull(vm.failure)
        assertEquals(listOf("pm_1"), vm.ids)
    }

    @Test
    fun aCardAlreadyGone_saysSo_andReloads() {
        val vm = open(cardJson("pm_1"), cardJson("pm_2"))
        routes.on(cardPath("pm_1"), errorJson(404, "not_found", "Payment method not found: pm_1"))
        routes.on(PAYMENT_METHODS_PATH, json(listJson(cardJson("pm_2"))))
        vm.askToRemove(vm.methods[0])

        vm.confirmRemoval().await()

        assertEquals("This payment method is no longer available.", vm.failure?.message)
        assertNull("nothing to retry", vm.failure?.retryRemoving)
        eventually { vm.ids == listOf("pm_2") }
    }
}
