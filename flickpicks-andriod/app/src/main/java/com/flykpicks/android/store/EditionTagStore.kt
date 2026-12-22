package com.flykpicks.android.store

import android.util.Log
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.service.EditionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The edition tags (EP-093), loaded once per app run: the server's list changes only with a
 * deploy. A failed load is silent: the form shows no tags, and the next caller tries again.
 */
@Singleton
class EditionTagStore @Inject constructor(private val service: EditionService) {

    private val mutex = Mutex()

    @Volatile
    private var loaded: List<EditionTagDTO>? = null

    /** The tags, in the order the form shows them; empty when they couldn't be loaded. */
    suspend fun tags(): List<EditionTagDTO> {
        loaded?.let { return it }
        return mutex.withLock {
            loaded ?: try {
                service.editionTags().also { loaded = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Edition tag fetch failed; the form shows none until a later load succeeds", e)
                emptyList()
            }
        }
    }

    /** Tag name → label, for showing an edition. Empty until [tags] has loaded them. */
    val labels: Map<String, String> get() = loaded.orEmpty().associate { it.tag to it.label }

    /** The list is stale: the server refused a tag from it (`invalid_edition_tag`). */
    fun invalidate() {
        loaded = null
    }

    private companion object {
        const val TAG = "EditionTagStore"
    }
}
