package com.flykpicks.android.store

import com.flykpicks.android.model.profile.AddressDTO
import com.flykpicks.android.service.AddressError
import com.flykpicks.android.service.AddressService
import com.flykpicks.android.testing.ADDRESSES_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.addressJson
import com.flykpicks.android.testing.addressPath
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.listJson
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Saved addresses against the production networking stack. */
class AddressStoreTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var store: AddressStore
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        store = AddressStore(AddressService(net.api()), appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
    }

    private fun ids() = store.state.value.addresses.map { it.id }

    private fun load() = runBlocking { store.load() }

    @Test
    fun loading_showsTheList() {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1", isDefault = true), addressJson("a2"))))

        load()

        assertEquals(listOf("a1", "a2"), ids())
        assertTrue(store.state.value.hasLoaded)
        assertTrue(checkNotNull(store.address("a1")).isDefault)
    }

    @Test
    fun aFailedLoad_saysWhy_onlyWhenThereIsNothingToShow() {
        routes.on(ADDRESSES_PATH, status(500), json(listJson(addressJson("a1"))), status(500))

        load()
        assertTrue(store.state.value.errorMessage != null)
        assertFalse(store.state.value.hasLoaded)

        load()
        load()
        assertEquals(listOf("a1"), ids())
        assertNull(store.state.value.errorMessage)
    }

    @Test
    fun aNewAddress_isPosted_thenTheListFetched() {
        routes.on(ADDRESSES_PATH, json(addressJson("a1")), json(listJson(addressJson("a1"))))

        runBlocking {
            store.save(AddressDTO(fullName = "Ada Lovelace", line1 = "1 Main St", city = "Springfield", state = "IL", postalCode = "62701", country = "US", isDefault = false))
        }

        val requests = routes.requestsTo(ADDRESSES_PATH)
        assertEquals(listOf("POST", "GET"), requests.map { it.method })
        assertEquals(
            """{"fullName":"Ada Lovelace","line1":"1 Main St","city":"Springfield","state":"IL","postalCode":"62701","country":"US","default":false}""",
            requests[0].body!!.utf8(),
        )
        assertEquals(listOf("a1"), ids())
    }

    @Test
    fun anEdit_isPut_toItsId() {
        routes.on(addressPath("a1"), json(addressJson("a1", line1 = "2 Elm St")))
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1", line1 = "2 Elm St"))))

        runBlocking {
            store.save(AddressDTO("a1", "Ada Lovelace", "2 Elm St", null, "Springfield", "IL", "62701", "US", isDefault = true))
        }

        assertEquals("PUT", routes.requestsTo(addressPath("a1")).single().method)
        assertEquals("2 Elm St", store.address("a1")?.line1)
    }

    @Test
    fun aRemoval_showsAtOnce_andALoadMeanwhileCantBringItBack() = runBlocking {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"), addressJson("a2"))))
        load()
        val held = routes.hold(addressPath("a1"))
        routes.on(addressPath("a1"), status(204))
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"), addressJson("a2"))))

        val removal = launch(Dispatchers.Default) { store.delete("a1") }
        routes.awaitRequests(addressPath("a1"), 1)
        assertEquals(listOf("a2"), ids())
        store.load()
        assertEquals("the server hasn't removed it yet, but it stays hidden", listOf("a2"), ids())

        held.countDown()
        removal.join()
        assertEquals(listOf("a2"), ids())
        assertEquals("DELETE", routes.requestsTo(addressPath("a1")).single().method)
    }

    @Test
    fun aRefusedRemoval_putsTheAddressBack() {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"), addressJson("a2"))))
        load()
        routes.on(addressPath("a1"), errorJson(404, "not_found", "Address not found: a1"))

        val failure = runBlocking { runCatching { store.delete("a1") }.exceptionOrNull() }

        assertEquals(AddressError.NotFound, failure)
        assertEquals(listOf("a1", "a2"), ids())
    }

    @Test
    fun theDefault_isSet_thenTheListFetched() {
        routes.on(addressPath("a2") + "/default", status(204))
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"), addressJson("a2", isDefault = true))))

        runBlocking { store.setDefault("a2") }

        assertEquals("PATCH", routes.requestsTo(addressPath("a2") + "/default").single().method)
        assertTrue(checkNotNull(store.address("a2")).isDefault)
    }

    @Test
    fun aChangeOfSession_dropsTheList_andAnAnswerInFlight() = runBlocking {
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"))))
        load()
        val held = routes.hold(ADDRESSES_PATH)
        routes.on(ADDRESSES_PATH, json(listJson(addressJson("a1"))))
        val loading = async(Dispatchers.Default) { store.load() }
        routes.awaitRequests(ADDRESSES_PATH, 2)

        store.reset()
        held.countDown()
        loading.await()

        assertEquals(AddressesState(), store.state.value)
    }
}
