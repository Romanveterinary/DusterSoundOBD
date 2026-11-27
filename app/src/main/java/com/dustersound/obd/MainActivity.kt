package com.dustersound.obd

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import com.dustersound.obd.net.Box26State
import com.dustersound.obd.ui.DiagnosticsScreen
import com.dustersound.obd.ui.SettingsSheet
import com.dustersound.obd.ui.SoundScreen
import com.dustersound.obd.ui.SpeedScreen
import com.dustersound.obd.ui.theme.AccentOrange
import com.dustersound.obd.ui.theme.AmoledBlack
import com.dustersound.obd.ui.theme.DusterSoundTheme
import com.dustersound.obd.ui.theme.StatusGreen
import com.dustersound.obd.ui.theme.StatusYellow
import com.dustersound.obd.ui.theme.SurfaceDark
import com.dustersound.obd.ui.theme.TextPrimary
import com.dustersound.obd.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private var pendingObdConnect = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val btGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            results[Manifest.permission.BLUETOOTH_CONNECT] == true
        } else {
            true
        }
        AppController.refreshPairedDevices()
        if (results[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            AppController.refreshWeather()
        }
        if (btGranted && pendingObdConnect) {
            pendingObdConnect = false
            AppController.connectObd()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        AppController.init(applicationContext)
        requestMissingPermissions(connectAfter = false)
        AppController.startForegroundIfNeeded()

        setContent {
            DusterSoundTheme {
                val settings by AppController.settings.collectAsState()
                val autoExit by AppController.autoExitTriggered.collectAsState()

                LaunchedEffect(autoExit) {
                    if (autoExit) {
                        AppController.consumeAutoExit()
                        finishAffinity()
                    }
                }

                LaunchedEffect(settings.keepScreenOn) {
                    if (settings.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(settings.orientationLock) {
                    requestedOrientation = when (settings.orientationLock) {
                        1 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        2 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                        3 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }

                MainAppShell(
                    onRequestObdConnect = {
                        if (hasBluetoothPermissions()) {
                            AppController.connectObd()
                        } else {
                            requestMissingPermissions(connectAfter = true)
                        }
                    },
                    onHudModeChanged = { hudActive ->
                        val lp = window.attributes
                        lp.screenBrightness = if (hudActive) {
                            1.0f
                        } else {
                            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        }
                        window.attributes = lp
                    },
                    onExitApp = {
                        AppController.shutdown(this@MainActivity)
                        finishAffinity()
                    }
                )
            }
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun requestMissingPermissions(connectAfter: Boolean) {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_SCAN
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_CONNECT
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.POST_NOTIFICATIONS
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (needed.isNotEmpty()) {
            pendingObdConnect = connectAfter
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            AppController.refreshPairedDevices()
            if (connectAfter) {
                AppController.connectObd()
            }
        }
    }
}

@Composable
private fun MainAppShell(
    onRequestObdConnect: () -> Unit,
    onHudModeChanged: (Boolean) -> Unit,
    onExitApp: () -> Unit
) {
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var navVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    val box26State by AppController.box26State.collectAsState()

    val box26Active = box26State !is Box26State.Off
    val box26Color = when (box26State) {
        is Box26State.Connected -> StatusGreen
        Box26State.Searching -> StatusYellow
        Box26State.Off -> TextSecondary
    }
    val box26Label = when (box26State) {
        is Box26State.Connected -> "BOX26 OK"
        Box26State.Searching -> "Пошук..."
        Box26State.Off -> "BOX26"
    }
    val box26Icon = if (box26State is Box26State.Connected) {
        Icons.Rounded.CastConnected
    } else {
        Icons.Rounded.Cast
    }

    LaunchedEffect(selectedTab) {
        AppController.setSpeedPriorityMode(selectedTab == 1)
        AppController.setDiagnosticsMode(selectedTab == 2)
    }

    LaunchedEffect(interactionTick, showSettings) {
        navVisible = true
        if (!showSettings) {
            delay(5000L)
            navVisible = false
        }
    }

    val tabs = listOf(
        "Звук" to Icons.Rounded.GraphicEq,
        "Швидкість" to Icons.Rounded.Speed,
        "Приборка" to Icons.Rounded.Dashboard
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press || event.type == PointerEventType.Release) {
                            navVisible = true
                            interactionTick++
                        }
                    }
                }
            }
    ) {
        Scaffold(
            containerColor = AmoledBlack,
            bottomBar = {
                AnimatedVisibility(
                    visible = !isLandscape && navVisible,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut()
                ) {
                    NavigationBar(containerColor = SurfaceDark) {
                        tabs.forEachIndexed { index, (label, icon) ->
                            NavigationBarItem(
                                selected = selectedTab == index,
                                onClick = {
                                    selectedTab = index
                                    interactionTick++
                                },
                                icon = { Icon(imageVector = icon, contentDescription = label) },
                                label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = AccentOrange,
                                    selectedTextColor = AccentOrange,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                    indicatorColor = AccentOrange.copy(alpha = 0.16f)
                                )
                            )
                        }
                        NavigationBarItem(
                            selected = box26Active,
                            onClick = {
                                AppController.toggleBox26Streaming()
                                interactionTick++
                            },
                            icon = { Icon(imageVector = box26Icon, contentDescription = "BOX26") },
                            label = { Text(box26Label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = box26Color,
                                selectedTextColor = box26Color,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = box26Color.copy(alpha = 0.16f)
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AnimatedVisibility(
                    visible = isLandscape && navVisible,
                    enter = slideInHorizontally { -it } + fadeIn(),
                    exit = slideOutHorizontally { -it } + fadeOut()
                ) {
                    NavigationRail(containerColor = SurfaceDark) {
                        tabs.forEachIndexed { index, (label, icon) ->
                            NavigationRailItem(
                                selected = selectedTab == index,
                                onClick = {
                                    selectedTab = index
                                    interactionTick++
                                },
                                icon = { Icon(imageVector = icon, contentDescription = label) },
                                label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = AccentOrange,
                                    selectedTextColor = AccentOrange,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                    indicatorColor = AccentOrange.copy(alpha = 0.16f)
                                )
                            )
                        }
                        NavigationRailItem(
                            selected = box26Active,
                            onClick = {
                                AppController.toggleBox26Streaming()
                                interactionTick++
                            },
                            icon = { Icon(imageVector = box26Icon, contentDescription = "BOX26") },
                            label = { Text(box26Label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = box26Color,
                                selectedTextColor = box26Color,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = box26Color.copy(alpha = 0.16f)
                            )
                        )
                    }
                }

                when (selectedTab) {
                    0 -> SoundScreen(
                        onOpenSettings = { showSettings = true },
                        onRequestObdConnect = onRequestObdConnect,
                        onExitApp = onExitApp,
                        modifier = Modifier.weight(1f)
                    )
                    1 -> SpeedScreen(
                        onHudModeChanged = onHudModeChanged,
                        modifier = Modifier.weight(1f)
                    )
                    else -> DiagnosticsScreen(
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            onDismiss = { showSettings = false },
            onExitApp = onExitApp
        )
    }
}
