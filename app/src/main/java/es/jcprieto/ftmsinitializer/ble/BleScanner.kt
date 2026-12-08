package es.jcprieto.ftmsinitializer.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import android.provider.Settings
import androidx.core.content.ContextCompat
import es.jcprieto.ftmsinitializer.ftms.FtmsUuids
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

data class Bike(val address: String, val name: String?)
data class ScanEntry(val bike: Bike, val rssi: Int, val advertisesFtms: Boolean)

enum class BleAvailability { Ready, NoHardware, PermissionRequired, BluetoothOff, LocationOff }
class ScanException(val code: Int) : Exception()

@SuppressLint("MissingPermission")
class BleScanner(private val context: Context) {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val modern get() = Build.VERSION.SDK_INT >= 31
    val permissions: Array<String>
        get() = if (modern) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun availability(): BleAvailability {
        if (adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            return BleAvailability.NoHardware
        }
        if (permissions.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }) {
            return BleAvailability.PermissionRequired
        }
        return try {
            when {
                adapter?.isEnabled != true -> BleAvailability.BluetoothOff
                !modern && !locationEnabled() -> BleAvailability.LocationOff
                else -> BleAvailability.Ready
            }
        } catch (_: SecurityException) {
            BleAvailability.PermissionRequired
        }
    }

    @Suppress("DEPRECATION")
    private fun locationEnabled(): Boolean = if (Build.VERSION.SDK_INT >= 28) {
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true
    } else {
        Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE,
            Settings.Secure.LOCATION_MODE_OFF) != Settings.Secure.LOCATION_MODE_OFF
    }

    fun transport(address: String): GattTransport? =
        adapter?.getRemoteDevice(address)?.let { AndroidGattTransport(context, it) }

    fun scan(broad: Boolean, address: String? = null) = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner ?: throw IllegalStateException()
        val service = ParcelUuid(FtmsUuids.service)
        val filters = when {
            address != null -> listOf(ScanFilter.Builder().setDeviceAddress(address).build())
            broad -> emptyList()
            else -> listOf(ScanFilter.Builder().setServiceUuid(service).build())
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val advertised = result.scanRecord
                trySend(ScanEntry(Bike(result.device.address, advertised?.deviceName), result.rssi,
                    advertised?.serviceUuids?.contains(service) == true))
            }

            override fun onScanFailed(errorCode: Int) {
                close(ScanException(errorCode))
            }
        }
        scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        awaitClose {
            try {
                scanner.stopScan(callback)
            } catch (_: SecurityException) {
                // Android already revoked access to the scanner.
            } catch (_: IllegalStateException) {
                // The adapter may have been switched off.
            }
        }
    }
}
