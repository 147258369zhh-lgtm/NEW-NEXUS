package io.github.mangi.nexo.ui.app

import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import io.github.mangi.nexo.ui.AppearanceSettingsScreen
import io.github.mangi.nexo.ui.SettingsScreen
import io.github.mangi.nexo.ui.components.NexoSettingsTheme
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.pages.providers.CapabilitySettingsScreen
import io.github.mangi.nexo.ui.voice.SpeechOssScreen
import io.github.mangi.nexo.ui.voice.SpeechRecognitionScreen
import io.github.mangi.nexo.ui.voice.SpeechSettingsScreen
import io.github.mangi.nexo.ui.voice.SpeechSynthesisScreen
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection

/** Static settings destinations. The shell retains navigation and back-stack ownership. */
internal fun NavEntryBuilder.registerSettingsDestinations(
    context: Context,
    swipeDismiss: NavSwipeDirection?,
    transition: NavTransition,
    pushRoute: (AppRoute) -> Unit,
    popRoute: () -> Unit,
    onOpenArchivedConversation: (String) -> Unit,
    onOpenArchivedMeeting: (String) -> Unit,
) {
    entry<AppRoute.Workspace>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            io.github.mangi.nexo.ui.screens.terminal.FilesAndArchiveScreen(popRoute, onOpenArchivedConversation, onOpenArchivedMeeting)
        }
    }
    entry<AppRoute.Projects>(swipeDismiss = swipeDismiss, transition = transition) {
        // Old saved navigation routes now open the same folder, never a separate workspace owner.
        NexoSettingsTheme {
            io.github.mangi.nexo.ui.screens.terminal.FilesAndArchiveScreen(popRoute, onOpenArchivedConversation, onOpenArchivedMeeting)
        }
    }
    entry<AppRoute.Settings>(swipeDismiss = swipeDismiss, transition = transition) {
        val appContext = context.applicationContext
        val selections = remember { Plugin2Store.settingsTakeoverFlow() }
        val selection by selections.collectAsState()
        // Restored navigation may compose this destination before the app's prewarm finishes.
        LaunchedEffect(appContext) { Plugin2Store.awaitSettingsTakeover(appContext) }
        selection?.takeIf { it.appContext === appContext }?.let { resolved ->
            NexoSettingsTheme {
                SettingsScreen(
                    context = context,
                    onNavigate = { route -> pushRoute(route) },
                    onBack = popRoute,
                    settingsTakeover = resolved.entry,
                )
            }
        }
    }
    entry<AppRoute.DigitalAssistantSettings>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            io.github.mangi.nexo.ui.DigitalAssistantSettingsScreen(
                onBack = popRoute, onNavigate = { pushRoute(it) },
            )
        }
    }
    entry<AppRoute.SearchGestureSettings>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            io.github.mangi.nexo.ui.SearchGestureSettingsScreen(
                onBack = popRoute, onNavigate = { pushRoute(it) },
            )
        }
    }
    entry<AppRoute.CapabilitySettings>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            CapabilitySettingsScreen(onBack = popRoute, onNavigate = pushRoute)
        }
    }
    entry<AppRoute.SpeechSettings>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            SpeechSettingsScreen(
                onBack = popRoute,
                onNavigate = { route -> pushRoute(route) },
            )
        }
    }
    entry<AppRoute.SpeechRecognition>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            SpeechRecognitionScreen(
                onBack = popRoute,
                onOpenOss = { pushRoute(AppRoute.SpeechOss) },
                onOpenLocalModels = { pushRoute(AppRoute.LocalModels) },
            )
        }
    }
    entry<AppRoute.SpeechWakeAndVoiceprint>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            SpeechRecognitionScreen(
                onBack = popRoute,
                onOpenOss = { pushRoute(AppRoute.SpeechOss) },
                onOpenLocalModels = { pushRoute(AppRoute.LocalModels) },
                wakeAndVoiceprintOnly = true,
            )
        }
    }
    entry<AppRoute.SpeechSynthesis>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            SpeechSynthesisScreen(
                onBack = popRoute,
                onOpenLocalModels = { pushRoute(AppRoute.LocalModels) },
            )
        }
    }
    entry<AppRoute.SpeechOss>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            SpeechOssScreen(onBack = popRoute, onOpenConnections = { pushRoute(AppRoute.ServiceConnections("OSS")) })
        }
    }
    entry<AppRoute.AppearanceSettings>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            AppearanceSettingsScreen(onBack = popRoute,
                onOpenMessageTypography = { pushRoute(AppRoute.MessageTypography) })
        }
    }
    entry<AppRoute.MessageTypography>(swipeDismiss = swipeDismiss, transition = transition) {
        NexoSettingsTheme {
            io.github.mangi.nexo.ui.MessageTypographyScreen(onBack = popRoute)
        }
    }
}
