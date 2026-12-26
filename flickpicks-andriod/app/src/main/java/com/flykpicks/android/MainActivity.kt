package com.flykpicks.android

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.flykpicks.android.api.AppUpdateGate
import com.flykpicks.android.push.PushPayload
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.RootNavigation
import com.flykpicks.android.ui.screens.auth.AuthViewModel
import com.flykpicks.android.ui.screens.update.UpdateRequiredGate
import com.flykpicks.android.ui.theme.FlykPicksTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var toastStore: ToastStore

    @Inject lateinit var updateGate: AppUpdateGate

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) noteNotificationTap(intent)
        // Transparent bars. Icon colors are set by whatever each screen draws behind them
        // (`StatusBarIcons` / `NavigationBarIcons`).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            FlykPicksTheme {
                // Activity-scoped: the shell and every auth screen share it.
                val authViewModel: AuthViewModel = hiltViewModel()
                // A build the server has refused shows only the update screen (DEC-36).
                UpdateRequiredGate(updateGate) { RootNavigation(authViewModel, toastStore) }
            }
        }
    }

    // singleTop: a tapped notification comes here while the app is open (CLI-50).
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        noteNotificationTap(intent)
    }

    /**
     * No notification names a screen to open yet: only the test push is sent, and which events
     * send the others is deferred (DEC-35). A tap opens the app where it was, as on iOS. When a
     * notification gains a key such as a title id, route it from here.
     */
    private fun noteNotificationTap(intent: Intent?) {
        val payload = PushPayload.from(intent?.extras) ?: return
        Log.i("Push", "Opened a ${payload.category ?: "uncategorized"} notification")
    }
}
