package com.flykpicks.android.ui.screens.profile

import androidx.lifecycle.SavedStateHandle
import com.flykpicks.android.service.AddressService
import com.flykpicks.android.store.AddressStore
import com.flykpicks.android.testing.ADDRESSES_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.addressJson
import com.flykpicks.android.testing.addressPath
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.listJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.navigation.NavRoutes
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The address list's actions and the form, against the production stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddressViewModelsTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var store: AddressStore
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        store = AddressStore(AddressService(net.api()), appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    private fun list(vararg addresses: String): AddressListViewModel {
        routes.on(ADDRESSES_PATH, json(listJson(*addresses)))
        return AddressListViewModel(store).also { eventually { store.state.value.hasLoaded } }
    }

    private fun form(id: String? = null) =
        AddressFormViewModel(SavedStateHandle(if (id != null) mapOf(NavRoutes.ARG_ID to id) else emptyMap()), store)

    private fun AddressFormViewModel.fill() {
        fullName = " Ada Lovelace "
        line1 = "1 Main St "
        line2 = "  "
        city = "Springfield"
        state = "IL"
        postalCode = "62701"
    }

    // MARK: List

    @Test
    fun removingAnAddress_asksFirst() {
        val vm = list(addressJson("a1"), addressJson("a2"))
        routes.on(addressPath("a1"), status(204))

        vm.askToRemove(checkNotNull(store.address("a1")))
        assertEquals("a1", vm.confirmingRemoval?.id)
        vm.cancelRemoval()
        assertNull(vm.confirmRemoval())

        vm.askToRemove(checkNotNull(store.address("a1")))
        vm.confirmRemoval().await()
        assertEquals(listOf("a2"), store.state.value.addresses.map { it.id })
    }

    @Test
    fun anAddressAlreadyGone_saysSo_andReloads() {
        val vm = list(addressJson("a1"), addressJson("a2"))
        routes.on(addressPath("a1") + "/default", errorJson(404, "not_found", "Address not found: a1"))
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a2"))))

        vm.setDefault(checkNotNull(store.address("a1"))).await()

        assertEquals("This address is no longer available.", vm.actionError)
        assertEquals(listOf("a2"), store.state.value.addresses.map { it.id })
        vm.dismissError()
        assertNull(vm.actionError)
    }

    // MARK: Form

    @Test
    fun aNewAddress_needsEveryFieldButLine2_andIsSavedTrimmed() {
        val vm = form()
        assertFalse(vm.isEditing)
        assertFalse(vm.canSave)
        vm.fill()
        vm.postalCode = " "
        assertFalse(vm.canSave)
        vm.postalCode = "62701"
        assertTrue(vm.canSave)
        routes.on(ADDRESSES_PATH, json(addressJson("a1")), json(listJson(addressJson("a1"))))

        vm.save().await()

        assertTrue(vm.isSaved)
        assertEquals(
            """{"fullName":"Ada Lovelace","line1":"1 Main St","city":"Springfield","state":"IL","postalCode":"62701","country":"US","default":false}""",
            routes.requestsTo(ADDRESSES_PATH).first().body!!.utf8(),
        )
        assertEquals("the list is fetched again", listOf("a1"), store.state.value.addresses.map { it.id })
    }

    @Test
    fun anEdit_startsFromTheAddress_andKeepsItTheDefault() {
        list(addressJson("a1", line1 = "1 Main St", isDefault = true))
        val vm = form("a1")
        eventually { !vm.isLoading }

        assertTrue(vm.isEditing)
        assertEquals("1 Main St", vm.line1)
        assertEquals("", vm.line2)
        vm.line1 = "2 Elm St"
        routes.on(addressPath("a1"), json(addressJson("a1", line1 = "2 Elm St", isDefault = true)))
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1", line1 = "2 Elm St", isDefault = true))))
        vm.save().await()

        val body = routes.requestsTo(addressPath("a1")).single().body!!.utf8()
        assertTrue(body, body.contains(""""line1":"2 Elm St"""") && body.endsWith(""""default":true}"""))
        assertTrue(vm.isSaved)
    }

    @Test
    fun afterProcessDeath_theAddressIsFetched() {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1", line1 = "9 Oak Ave"))))

        val vm = form("a1")
        eventually { !vm.isLoading }

        assertEquals("9 Oak Ave", vm.line1)
        assertNull(vm.loadError)
    }

    @Test
    fun anAddressThatsGone_cantBeEdited() {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a2"))))

        val vm = form("a1")
        eventually { !vm.isLoading }

        assertEquals("This address is no longer available.", vm.loadError)
        vm.fill()
        assertFalse("nothing to update", vm.canSave)
    }

    @Test
    fun aCountryNotOnTheList_isStillOffered() {
        val vm = form()
        assertEquals(15, vm.countries.size)
        vm.country = "CH"
        assertEquals("CH" to "CH", vm.countries.last())
    }

    @Test
    fun aRefusedSave_saysWhy_andStays() {
        val vm = form()
        vm.fill()
        routes.on(ADDRESSES_PATH, errorJson(400, "invalid_request", "postalCode is required"))

        vm.save().await()

        assertEquals("postalCode is required", vm.errorMessage)
        assertFalse(vm.isSaved)
        assertFalse(vm.isSaving)
    }
}
