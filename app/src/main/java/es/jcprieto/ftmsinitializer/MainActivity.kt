package es.jcprieto.ftmsinitializer

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import es.jcprieto.ftmsinitializer.domain.Stage
import es.jcprieto.ftmsinitializer.launcher.TargetAppLauncher
import es.jcprieto.ftmsinitializer.ui.InitializationViewModel
import es.jcprieto.ftmsinitializer.ui.InitializerScreen
import es.jcprieto.ftmsinitializer.ui.Screen
import es.jcprieto.ftmsinitializer.ui.theme.FTMSInitializerTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: InitializationViewModel by viewModels()

    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.refreshAvailability()
    }
    private val settings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.refreshAvailability()
    }
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        it?.let(model::exportLog)
    }

    private val bluetoothChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            model.refreshAvailability()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.state.collect { state ->
                    if (state.launchPending) {
                        model.takeAutoLaunch()?.let { target ->
                            model.launchResult(TargetAppLauncher.open(this@MainActivity, target))
                        }
                    }
                }
            }
        }
        setContent {
            val state by model.state.collectAsState()
            BackHandler(enabled = state.screen != Screen.Main || state.busy) {
                if (state.busy) model.cancelSession() else model.navigate(Screen.Main)
            }
            FTMSInitializerTheme {
                InitializerScreen(
                    state = state,
                    model = model,
                    askPermissions = { requestPermissions.launch(model.permissions) },
                    enableBluetooth = { openSettings(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
                    openAppSettings = {
                        openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null)))
                    },
                    enableLocation = { openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                    onExport = { createDocument.launch("ftms-diagnostic.txt") },
                    openTarget = {
                        val current = model.state.value
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            !current.busy && current.session.stage == Stage.Completed) {
                            model.launchResult(TargetAppLauncher.open(this, current.preferences.target))
                        }
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, bluetoothChanges, IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }, ContextCompat.RECEIVER_EXPORTED)
        model.refreshAvailability()
    }

    override fun onResume() {
        super.onResume()
        model.refreshAvailability()
    }

    override fun onStop() {
        unregisterReceiver(bluetoothChanges)
        if (!isChangingConfigurations) model.leaveFlow()
        super.onStop()
    }

    private fun openSettings(intent: Intent) {
        try {
            settings.launch(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            model.refreshAvailability()
        } catch (_: SecurityException) {
            model.refreshAvailability()
        }
    }
}
