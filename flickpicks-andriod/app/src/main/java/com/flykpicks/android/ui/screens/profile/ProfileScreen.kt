package com.flykpicks.android.ui.screens.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Help
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.model.profile.UserProfileDTO
import com.flykpicks.android.store.ProfileState
import com.flykpicks.android.ui.components.DecoCTAButton
import com.flykpicks.android.ui.components.DecoCTAVariant
import com.flykpicks.android.ui.components.DecoSectionHeader
import com.flykpicks.android.ui.components.NavRow
import com.flykpicks.android.ui.components.TopBand
import com.flykpicks.android.ui.components.TopBandDefaults
import com.flykpicks.android.ui.components.WordmarkHeader
import com.flykpicks.android.ui.components.decoCard
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.textileBackground

/**
 * Blueprint §10.8, iOS `ProfileView`. [onOpen] takes a row's route; [onLogout] runs once the
 * user has confirmed.
 */
@Composable
fun ProfileScreen(viewModel: ProfileViewModel, onOpen: (String) -> Unit, onLogout: () -> Unit) {
    val menu by viewModel.menu.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()

    // Every time the screen comes back into view, as iOS's `.task` does.
    LaunchedEffect(Unit) { viewModel.refreshFlags() }

    // The system photo picker: no storage permission, and only the photo chosen is shared.
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) viewModel.uploadAvatar(uri.toString())
    }

    ProfileContent(
        menu = menu,
        profile = profile,
        isChangingAvatar = viewModel.isChangingAvatar,
        onLoadProfile = { viewModel.loadProfile() },
        onEditProfile = viewModel::startEditing,
        onChoosePhoto = { pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
        onRemovePhoto = { viewModel.removeAvatar() },
        onOpen = onOpen,
        onLogout = onLogout,
    )

    viewModel.edit?.let { sheet ->
        EditProfileSheet(
            state = sheet,
            onFirstNameChange = viewModel::onFirstNameChange,
            onLastNameChange = viewModel::onLastNameChange,
            onDisplayNameChange = viewModel::onDisplayNameChange,
            onPublicNameSourceChange = viewModel::onPublicNameSourceChange,
            onSave = { viewModel.saveProfile() },
            onCancel = viewModel::cancelEditing,
        )
    }

    viewModel.avatarError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissAvatarError,
            title = { Text("Couldn't change your photo") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissAvatarError) { Text("OK") } },
        )
    }
}

/** Wordmark, header card, the sections the flags allow, and Log Out, scrolling under the band. */
@Composable
internal fun ProfileContent(
    menu: ProfileMenu,
    profile: ProfileState,
    isChangingAvatar: Boolean,
    onLoadProfile: () -> Unit,
    onEditProfile: () -> Unit,
    onChoosePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onOpen: (String) -> Unit,
    onLogout: () -> Unit,
) {
    var confirmingLogout by rememberSaveable { mutableStateOf(false) }
    var choosingPhoto by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().textileBackground()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(top = TopBandDefaults.ContentTopPadding, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            WordmarkHeader(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp))

            if (menu.showsHeader) {
                ProfileHeaderCard(
                    state = profile,
                    isChangingAvatar = isChangingAvatar,
                    onAppear = onLoadProfile,
                    onEdit = onEditProfile,
                    onAvatarClick = { choosingPhoto = true },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            menu.sections.forEach { section ->
                Column(Modifier.padding(horizontal = 20.dp)) {
                    DecoSectionHeader(section.title, Modifier.padding(bottom = 4.dp), showRules = true)
                    Column(Modifier.fillMaxWidth().decoCard()) {
                        section.rows.forEach { row ->
                            NavRow(row.icon, row.title, onClick = row.route?.let { route -> { onOpen(route) } })
                        }
                    }
                }
            }

            DecoCTAButton(
                "Log Out",
                onClick = { confirmingLogout = true },
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
                leadingIcon = Icons.AutoMirrored.Outlined.Logout,
                variant = DecoCTAVariant.Danger,
            )
        }
        TopBand()
    }

    if (confirmingLogout) {
        AlertDialog(
            onDismissRequest = { confirmingLogout = false },
            title = { Text("Log out?") },
            text = { Text("You'll need to sign in again to see your library.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingLogout = false
                    onLogout()
                }) { Text("Log Out", color = FlykColors.DangerRed) }
            },
            dismissButton = { TextButton(onClick = { confirmingLogout = false }) { Text("Cancel") } },
        )
    }

    if (choosingPhoto) {
        ProfilePhotoOptions(
            hasPhoto = profile.profile?.avatarUrl != null,
            onChoose = {
                choosingPhoto = false
                onChoosePhoto()
            },
            onRemove = {
                choosingPhoto = false
                onRemovePhoto()
            },
            onDismiss = { choosingPhoto = false },
        )
    }
}

private val ProfileRow.icon: ImageVector
    get() = when (this) {
        ProfileRow.SECURITY -> Icons.Outlined.Security
        ProfileRow.NOTIFICATIONS -> Icons.Outlined.Notifications
        ProfileRow.PAYMENT_WALLET -> Icons.Outlined.CreditCard
        ProfileRow.SHIPPING_ADDRESSES -> Icons.Outlined.Inventory2
        ProfileRow.MEMBERSHIP -> Icons.Outlined.Stars
        ProfileRow.ORDERS -> Icons.Outlined.ShoppingBag
        ProfileRow.DISPUTES -> Icons.Outlined.Feedback
        ProfileRow.SELLER_DASHBOARD -> Icons.Outlined.BarChart
        ProfileRow.COLLECTION_INSIGHTS -> Icons.Outlined.PieChart
        ProfileRow.APPEARANCE -> Icons.Outlined.Palette
        ProfileRow.HELP_SUPPORT -> Icons.AutoMirrored.Outlined.Help
    }

/**
 * Avatar, public name, role chips and membership tier, with an edit button (iOS
 * `ProfileHeaderView`). Asks for the profile each time it comes into view.
 */
@Composable
private fun ProfileHeaderCard(
    state: ProfileState,
    isChangingAvatar: Boolean,
    onAppear: () -> Unit,
    onEdit: () -> Unit,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onAppear() }
    val profile = state.profile

    Row(
        modifier.fillMaxWidth().decoCard().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileAvatar(
            avatarUrl = profile?.avatarUrl,
            isBusy = isChangingAvatar,
            // There's nothing to change until the profile has arrived.
            onClick = onAvatarClick.takeIf { profile != null && !isChangingAvatar },
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                profile != null -> {
                    Text(profile.publicName, style = FlykType.Title3.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
                    if (profile.roles.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            profile.roles.forEach { RoleChip(it) }
                        }
                    }
                    state.membership?.let {
                        Text(it.membershipTier.displayName, style = FlykType.Caption, color = FlykColors.InkMuted)
                    }
                }
                state.errorMessage != null -> {
                    Text("Profile unavailable", style = FlykType.Subheadline, color = FlykColors.InkMuted)
                    Text(
                        "Try Again",
                        modifier = Modifier.clickable(role = Role.Button, onClick = onAppear),
                        style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.Brass,
                    )
                }
                else -> CircularProgressIndicator(Modifier.size(20.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            }
        }
        if (profile != null) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(FlykColors.Brass), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit profile", tint = FlykColors.Surface, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** 60dp circle: the photo, or a brass silhouette; a camera badge says it can be changed. */
@Composable
private fun ProfileAvatar(avatarUrl: String?, isBusy: Boolean, onClick: (() -> Unit)?) {
    Box(
        Modifier
            .size(60.dp)
            .semantics { contentDescription = "Profile photo" }
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = "Change profile photo", role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
    ) {
        val circle = Modifier.size(60.dp).clip(CircleShape)
        if (avatarUrl != null) {
            var loading by remember(avatarUrl) { mutableStateOf(true) }
            AsyncImage(
                model = avatarUrl,
                contentDescription = null,
                modifier = circle,
                contentScale = ContentScale.Crop,
                onState = { loading = it is AsyncImagePainter.State.Loading },
            )
            if (loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            }
        } else {
            Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = FlykColors.Brass, modifier = circle)
        }
        Box(circle.border(1.5.dp, FlykColors.Brass.copy(alpha = 0.55f), CircleShape))
        if (isBusy) {
            Box(circle.background(FlykColors.Ink.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = FlykColors.Surface, strokeWidth = 2.dp)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(20.dp)
                .clip(CircleShape)
                .background(FlykColors.Surface)
                .padding(1.dp)
                .clip(CircleShape)
                .background(FlykColors.Brass),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = FlykColors.Surface, modifier = Modifier.size(11.dp))
        }
    }
}

@Composable
private fun RoleChip(role: String) {
    Text(
        role.uppercase(),
        modifier = Modifier
            .clip(CircleShape)
            .background(FlykColors.Brass.copy(alpha = 0.15f))
            .border(0.5.dp, FlykColors.Brass.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = FlykType.Caption2.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
        color = FlykColors.Brass,
    )
}

/** iOS's "Profile Photo" confirmation dialog, as an action sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePhotoOptions(hasPhoto: Boolean, onChoose: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = FlykColors.Surface,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                "Profile Photo",
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                style = FlykType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                color = FlykColors.InkMuted,
                textAlign = TextAlign.Center,
            )
            SheetOption("Choose Photo", FlykColors.Ink, onChoose)
            if (hasPhoto) SheetOption("Remove Photo", FlykColors.DangerRed, onRemove)
            SheetOption("Cancel", FlykColors.InkMuted, onDismiss)
        }
    }
}

@Composable
private fun SheetOption(title: String, color: Color, onClick: () -> Unit) {
    HorizontalDivider(color = FlykColors.Ink.copy(alpha = 0.08f))
    Text(
        title,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 16.dp),
        style = FlykType.Body,
        color = color,
        textAlign = TextAlign.Center,
    )
}

private val PreviewProfile = UserProfileDTO(
    userId = "user-1", firstName = "Ada", lastName = "Lovelace", displayName = "ada", email = "ada@example.com",
    avatarUrl = null, roles = listOf("USER", "SELLER"), createdAt = "2026-01-02T03:04:05Z",
    publicNameSource = PublicNameSource.FIRST_NAME,
)

@Preview(device = "spec:width=411dp,height=1400dp")
@Composable
private fun ProfilePreview() {
    FlykPicksTheme {
        ProfileContent(
            menu = profileMenu(
                listOf(
                    "profile_header_enabled", "profile_appearance_enabled", "profile_membership_enabled",
                    "profile_order_history_enabled", "profile_help_support_enabled", "profile_referral_enabled",
                ).associateWith { true },
            ),
            profile = ProfileState(PreviewProfile, MembershipDTO("PREMIUM", 9.99, null, isCanceled = false)),
            isChangingAvatar = false,
            onLoadProfile = {}, onEditProfile = {}, onChoosePhoto = {}, onRemovePhoto = {}, onOpen = {}, onLogout = {},
        )
    }
}
