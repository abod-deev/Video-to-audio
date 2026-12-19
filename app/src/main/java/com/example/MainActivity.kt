package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.di.AppContainer
import com.example.domain.model.ThemeMode
import com.example.ui.GhilafApp
import com.example.ui.StudioViewModel
import com.example.ui.theme.GhilafTheme

import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import com.example.video.service.VideoConversionService
import com.example.video.ui.VideoConverterViewModel

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer by lazy {
        (application as? GhilafApplication)?.container ?: AppContainer(applicationContext)
    }

    private val viewModel: StudioViewModel by viewModels {
        StudioViewModel.Factory(application, appContainer)
    }

    private val videoViewModel: VideoConverterViewModel by viewModels {
        VideoConverterViewModel.Factory(application, appContainer)
    }

    private val pendingVideoDestination = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractNotificationDestination(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val pendingDest by pendingVideoDestination
            val useDarkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GhilafTheme(darkTheme = useDarkTheme) {
                    GhilafApp(
                        viewModel = viewModel,
                        videoViewModel = videoViewModel,
                        pendingVideoDestination = pendingDest,
                        onConsumeVideoDestination = { pendingVideoDestination.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractNotificationDestination(intent)
    }

    private fun extractNotificationDestination(intent: Intent?) {
        val dest = intent?.getStringExtra(VideoConversionService.EXTRA_DESTINATION)
        if (!dest.isNullOrBlank()) {
            pendingVideoDestination.value = dest
            intent.removeExtra(VideoConversionService.EXTRA_DESTINATION)
        }
    }
}
