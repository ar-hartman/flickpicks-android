package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.image.BackPhotoBarcodeReader
import com.flykpicks.android.image.DiscPhoto
import com.flykpicks.android.image.DiscPhotoEncoder
import com.flykpicks.android.image.barcodesMatch
import com.flykpicks.android.service.SubmissionPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Photos of a disc's case, taken for upload (iOS `CasePhotoStore`): the disc form's (DEC-45) and
 * the scan's fill-in add's (DEC-45 (7), CLI-62). Each is prepared as soon as it's taken, so one
 * that can't be read says so before anything is sent, and the back one is read for the scanned
 * barcode [upc] gives (CLI-29's check, which only warns).
 */
class CasePhotos(
    private val scope: CoroutineScope,
    private val encoder: DiscPhotoEncoder,
    private val backReader: BackPhotoBarcodeReader,
    /** The barcode the back photo should show; null skips the check. */
    private val upc: () -> String?,
) {
    var photos by mutableStateOf<Map<DiscPhotoKind, DiscPhoto>>(emptyMap())
        private set

    /** The photo being prepared, if any. */
    var preparing by mutableStateOf<DiscPhotoKind?>(null)
        private set

    /** Why the last photo couldn't be used. */
    var error by mutableStateOf<String?>(null)
        private set

    /** What the back photo showed; null until one is read, or if it couldn't be. */
    var backCheck by mutableStateOf<BackPhotoCheck?>(null)
        private set

    private var job: Job? = null
    private var generation = 0

    /** Every one of [kinds] is taken and none is still being prepared. */
    fun hasAll(kinds: Collection<DiscPhotoKind>): Boolean = preparing == null && kinds.all { it in photos }

    /** The front and back, for an add that names its release's format; null until both are there. */
    val fillIn: SubmissionPhotos?
        get() = if (hasAll(FILL_IN)) SubmissionPhotos(front = photos[DiscPhotoKind.FRONT], back = photos[DiscPhotoKind.BACK]) else null

    /** A photo the user took or picked, at the content URI [photoUri], for [kind]. */
    fun attach(kind: DiscPhotoKind, photoUri: String): Job {
        job?.cancel()
        error = null
        preparing = kind
        if (kind == DiscPhotoKind.BACK) backCheck = null
        // A retake replaces a photo still being prepared; only the latest one clears the spinner.
        val current = ++generation
        return scope.launch {
            try {
                val photo = encoder.encode(photoUri)
                photos = photos + (kind to photo)
                if (kind == DiscPhotoKind.BACK) backCheck = checkBack(photo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userFacingMessage
            } finally {
                if (current == generation) preparing = null
            }
        }.also { job = it }
    }

    fun remove(kind: DiscPhotoKind) {
        photos = photos - kind
        if (kind == DiscPhotoKind.BACK) backCheck = null
    }

    /** The camera or picker couldn't be opened (no permission, no camera app). */
    fun unavailable(message: String) {
        error = message
    }

    fun clearError() {
        error = null
    }

    /** Forgets every photo, and stops one being prepared. */
    fun clear() {
        job?.cancel()
        job = null
        photos = emptyMap()
        preparing = null
        error = null
        backCheck = null
    }

    private suspend fun checkBack(photo: DiscPhoto): BackPhotoCheck? {
        val scanned = upc() ?: return null
        val found = try {
            backReader.read(photo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        return when {
            found.isEmpty() -> BackPhotoCheck.NOT_FOUND
            barcodesMatch(scanned, found) -> BackPhotoCheck.MATCH
            else -> BackPhotoCheck.MISMATCH
        }
    }

    companion object {
        /** What naming a release's format on its add needs: the case's front and back. */
        val FILL_IN = listOf(DiscPhotoKind.FRONT, DiscPhotoKind.BACK)
    }
}
