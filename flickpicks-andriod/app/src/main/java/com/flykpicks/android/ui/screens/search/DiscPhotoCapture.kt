package com.flykpicks.android.ui.screens.search

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/** Opens the camera or the photo picker for one of the case's photos. */
internal class DiscPhotoActions(val take: (DiscPhotoKind) -> Unit, val choose: (DiscPhotoKind) -> Unit)

/**
 * The camera (the system's camera app, writing into this app's cache) and the system photo
 * picker, for the submission's photos. [onPhoto] gets the kind and a content URI the app can
 * read; [onUnavailable] a message when neither can be opened. Photos taken are deleted when the
 * sheet closes (by then [onPhoto]'s encoder has read them), but not when the activity is only
 * being recreated, since the camera app may still be writing one.
 *
 * The app holds the CAMERA permission for the scanner, and Android refuses the camera intent to
 * an app that declares the permission without holding it, so it's asked for first if revoked.
 */
@Composable
internal fun rememberDiscPhotoActions(
    onPhoto: (DiscPhotoKind, String) -> Unit,
    onUnavailable: (String) -> Unit,
): DiscPhotoActions {
    val context = LocalContext.current
    // Saved, so a camera app that outlives this activity's configuration still lands its photo.
    var pendingKind by rememberSaveable { mutableStateOf<DiscPhotoKind?>(null) }
    var pendingUri by rememberSaveable { mutableStateOf<String?>(null) }

    val takePicture = rememberLauncherForActivityResult(TakePicture()) { saved ->
        val kind = pendingKind
        val uri = pendingUri
        if (saved && kind != null && uri != null) onPhoto(kind, uri)
    }
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val kind = pendingKind
        if (uri != null && kind != null) onPhoto(kind, uri.toString())
    }

    fun launchCamera() {
        val kind = pendingKind ?: return
        val uri = newPhotoUri(context, kind)
        pendingUri = uri.toString()
        try {
            takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            onUnavailable("There\u2019s no camera app to take the photo. Choose one from your photos instead.")
        }
    }

    val requestCamera = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) {
            launchCamera()
        } else {
            onUnavailable("Allow camera access in Settings to take the photo, or choose one from your photos.")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (context.findActivity()?.isChangingConfigurations != true) photoDirectory(context).deleteRecursively()
        }
    }

    return DiscPhotoActions(
        take = { kind ->
            pendingKind = kind
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (granted) launchCamera() else requestCamera.launch(Manifest.permission.CAMERA)
        },
        choose = { kind ->
            pendingKind = kind
            pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        },
    )
}

/** Each capture gets a new file, so a retake can't be confused with the photo it replaces. */
private fun newPhotoUri(context: Context, kind: DiscPhotoKind): Uri {
    val directory = photoDirectory(context).apply { mkdirs() }
    val file = File(directory, "${kind.part}-${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}$DISC_PHOTO_AUTHORITY_SUFFIX", file)
}

private fun photoDirectory(context: Context) = File(context.cacheDir, DISC_PHOTO_DIRECTORY)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Matches the provider in the manifest and `res/xml/disc_photo_paths.xml`. */
private const val DISC_PHOTO_AUTHORITY_SUFFIX = ".discphotos"
private const val DISC_PHOTO_DIRECTORY = "disc-photos"
