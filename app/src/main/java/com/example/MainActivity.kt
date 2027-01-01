package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.TakeStatus
import com.example.ui.screens.ProcessingScreen
import com.example.ui.screens.RecordScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.TakeScreen
import com.example.ui.theme.SalviaVocaloTheme
import com.example.ui.theme.StudioColors
import com.example.ui.theme.StudioRadius
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object StudioRoute

@Serializable
data class RecordRoute(val editTakeId: String? = null)

@Serializable
data class ProcessingRoute(val id: String)

@Serializable
data class TakeRoute(val id: String)

@Serializable
data object SettingsRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            SalviaVocaloTheme {
                // Persian studio app always renders right-to-left; time/units switch to LTR locally.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    SalviaVocaloApp()
                }
            }
        }
    }
}

@Composable
private fun SalviaVocaloApp(
    viewModel: StudioViewModel = viewModel(),
) {
    val navController = rememberNavController()
    val store by viewModel.storeState.collectAsStateWithLifecycle()
    val processState by viewModel.processState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val undoLabel = stringResource(R.string.studio_undo)
    val deletedFormat = stringResource(R.string.studio_deleted_format)
    val takeFallbackTitle = stringResource(R.string.take_fallback_title)

    fun showDeleteToast(takeId: String, title: String) {
        val undo = viewModel.deleteTake(takeId)
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = String.format(deletedFormat, title),
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                undo()
            } else {
                // Undo window is over: now the take's audio files can be removed.
                viewModel.purgeDeletedTake(takeId)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Background),
    ) {
        NavHost(
            navController = navController,
            startDestination = StudioRoute,
        ) {
            composable<StudioRoute> {
                StudioScreen(
                    store = store,
                    onOpenSettings = { navController.navigate(SettingsRoute) },
                    onNewTake = { navController.navigate(RecordRoute()) },
                    onOpenTake = { take ->
                        if (take.status == TakeStatus.DONE) {
                            navController.navigate(TakeRoute(take.id))
                        } else {
                            navController.navigate(ProcessingRoute(take.id))
                        }
                    },
                    onDeleteTake = { take -> showDeleteToast(take.id, take.title) },
                )
            }

            composable<RecordRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<RecordRoute>()
                RecordScreen(
                    store = store,
                    viewModel = viewModel,
                    editTakeId = route.editTakeId,
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(StudioRoute) { popUpTo(0) }
                        }
                    },
                    onRecorded = { id ->
                        navController.navigate(ProcessingRoute(id)) {
                            popUpTo<RecordRoute> { inclusive = true }
                        }
                    },
                )
            }

            composable<ProcessingRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<ProcessingRoute>()
                ProcessingScreen(
                    takeId = route.id,
                    store = store,
                    processState = processState,
                    onStart = { id -> viewModel.processTake(id) },
                    onDone = { id ->
                        viewModel.clearCompletedProcessFlag(id)
                        navController.navigate(TakeRoute(id)) {
                            popUpTo<ProcessingRoute> { inclusive = true }
                        }
                    },
                    onDelete = { id ->
                        val title = store.takes.firstOrNull { it.id == id }?.title ?: takeFallbackTitle
                        showDeleteToast(id, title)
                        navController.navigate(StudioRoute) {
                            popUpTo(0)
                        }
                    },
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(StudioRoute) { popUpTo(0) }
                        }
                    },
                )
            }

            composable<TakeRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<TakeRoute>()
                TakeScreen(
                    takeId = route.id,
                    store = store,
                    viewModel = viewModel,
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(StudioRoute) { popUpTo(0) }
                        }
                    },
                    onDelete = { id ->
                        val title = store.takes.firstOrNull { it.id == id }?.title ?: takeFallbackTitle
                        showDeleteToast(id, title)
                        navController.navigate(StudioRoute) {
                            popUpTo(0)
                        }
                    },
                    onReprocess = { id ->
                        navController.navigate(ProcessingRoute(id)) {
                            popUpTo<TakeRoute> { inclusive = true }
                        }
                    },
                    onEditSegments = { id ->
                        navController.navigate(RecordRoute(editTakeId = id))
                    },
                )
            }

            composable<SettingsRoute> {
                SettingsScreen(
                    settings = store.settings,
                    onChangeQualityMode = { mode ->
                        viewModel.updateSettings { it.copy(qualityMode = mode) }
                    },
                    onChangeTargetLufs = { lufs ->
                        viewModel.updateSettings { it.copy(targetLufs = lufs) }
                    },
                    onChangeMonitorGain = { gain ->
                        viewModel.updateSettings { it.copy(monitorGain = gain) }
                    },
                    onChangePreRoll = { sec ->
                        viewModel.updateSettings { it.copy(preRollSec = sec) }
                    },
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(StudioRoute) { popUpTo(0) }
                        }
                    },
                )
            }
        }

        // Undo snackbar positioned cleanly above the bottom record button and nav bar.
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 92.dp),
        ) { data ->
            Snackbar(
                shape = RoundedCornerShape(StudioRadius.Control),
                containerColor = StudioColors.Secondary,
                contentColor = StudioColors.Foreground,
                action = {
                    data.visuals.actionLabel?.let { label ->
                        TextButton(onClick = { data.performAction() }) {
                            Text(
                                text = label,
                                color = StudioColors.CleanInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                },
            ) {
                Text(text = data.visuals.message, color = Color(0xFFF4F4F5))
            }
        }
    }
}
