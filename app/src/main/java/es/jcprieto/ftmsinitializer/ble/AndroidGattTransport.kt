package es.jcprieto.ftmsinitializer.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattConnectionSettings
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.SystemClock
import es.jcprieto.ftmsinitializer.ftms.FtmsUuids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

// Platform calls are contained here and can throw if permissions are revoked mid-session.
@SuppressLint("MissingPermission")
class AndroidGattTransport(private val context: Context, private val device: BluetoothDevice) : GattTransport {
    private val callbacks = Channel<GattEvent>(capacity = 128)
    private val disconnected = CompletableDeferred<Int>()
    private val closed = AtomicBoolean()
    private var gatt: BluetoothGatt? = null
    override val events: ReceiveChannel<GattEvent> get() = callbacks

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when {
                newState == BluetoothProfile.STATE_DISCONNECTED -> {
                    disconnected.complete(status)
                    emit(GattEvent.Disconnected(status))
                }
                newState == BluetoothProfile.STATE_CONNECTED || status != BluetoothGatt.GATT_SUCCESS ->
                    complete(GattOperation.Connect, status)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) =
            complete(GattOperation.Discover, status)

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == FtmsUuids.cccd && descriptor.characteristic.service.uuid == FtmsUuids.service) {
                complete(GattOperation.Descriptor, status, descriptor.characteristic.uuid)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int,
        ) {
            if (characteristic.service.uuid == FtmsUuids.service) {
                complete(GattOperation.Write, status, characteristic.uuid)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int,
        ) = readCompleted(characteristic, status)

        @Deprecated("Compatibility callback for API 26–32")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int,
        ) {
            if (Build.VERSION.SDK_INT < 33) readCompleted(characteristic, status)
        }

        private fun readCompleted(characteristic: BluetoothGattCharacteristic, status: Int) {
            if (characteristic.service.uuid == FtmsUuids.service) {
                complete(GattOperation.Read, status, characteristic.uuid)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
        ) = notification(characteristic, value)

        @Deprecated("Compatibility callback for API 26–32")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) characteristic.value?.let { notification(characteristic, it) }
        }

        private fun notification(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.service.uuid == FtmsUuids.service) {
                emit(GattEvent.Notification(characteristic.uuid, value.copyOf(), SystemClock.elapsedRealtime()))
            }
        }
    }

    private fun emit(event: GattEvent) {
        if (!closed.get() && callbacks.trySend(event).isFailure) {
            callbacks.close(GattException(GattFailure.EventOverflow))
        }
    }

    private fun complete(operation: GattOperation, status: Int, uuid: UUID? = null) =
        emit(GattEvent.Completed(GattCompletion(operation, uuid), status))

    override fun connect(): Boolean {
        check(gatt == null && !closed.get())
        gatt = if (Build.VERSION.SDK_INT >= 37) {
            val settings = BluetoothGattConnectionSettings.Builder()
                .setTransport(BluetoothDevice.TRANSPORT_LE)
                .setAutoConnectEnabled(false)
                .setAutomaticMtuEnabled(false)
                .build()
            device.connectGatt(settings, context.mainExecutor, callback)
        } else {
            connectLegacy()
        }
        return gatt != null
    }

    @Suppress("DEPRECATION")
    private fun connectLegacy(): BluetoothGatt? =
        device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)

    override fun discover(): Boolean = gatt?.discoverServices() == true

    private fun characteristic(uuid: UUID): BluetoothGattCharacteristic? =
        gatt?.getService(FtmsUuids.service)?.getCharacteristic(uuid)

    override fun characteristics(): FtmsCharacteristics {
        val control = characteristic(FtmsUuids.controlPoint)
        val data = characteristic(FtmsUuids.indoorBikeData)
        val controlProperties = BluetoothGattCharacteristic.PROPERTY_WRITE or
            BluetoothGattCharacteristic.PROPERTY_INDICATE
        val required = control.hasProperties(controlProperties) &&
            control?.getDescriptor(FtmsUuids.cccd) != null &&
            data.hasProperties(BluetoothGattCharacteristic.PROPERTY_NOTIFY) &&
            data?.getDescriptor(FtmsUuids.cccd) != null
        return FtmsCharacteristics(required,
            characteristic(FtmsUuids.feature).hasProperties(BluetoothGattCharacteristic.PROPERTY_READ))
    }

    private fun BluetoothGattCharacteristic?.hasProperties(mask: Int): Boolean =
        ((this?.properties ?: 0) and mask) == mask

    override fun readFeature(): Boolean {
        val feature = characteristic(FtmsUuids.feature) ?: return false
        return gatt?.readCharacteristic(feature) == true
    }

    override fun subscribe(characteristic: UUID, value: ByteArray): Boolean {
        val connection = gatt ?: return false
        val target = characteristic(characteristic) ?: return false
        val descriptor = target.getDescriptor(FtmsUuids.cccd) ?: return false
        if (!connection.setCharacteristicNotification(target, true)) return false
        return if (Build.VERSION.SDK_INT >= 33) {
            connection.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            writeLegacy(connection, descriptor, value.copyOf())
        }
    }

    override fun writeControl(value: ByteArray): Boolean {
        val connection = gatt ?: return false
        val target = characteristic(FtmsUuids.controlPoint) ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            connection.writeCharacteristic(target, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            writeLegacy(connection, target, value.copyOf())
        }
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(connection: BluetoothGatt, descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean =
        descriptor.setValue(value) && connection.writeDescriptor(descriptor)

    @Suppress("DEPRECATION")
    private fun writeLegacy(
        connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
    ): Boolean {
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return characteristic.setValue(value) && connection.writeCharacteristic(characteristic)
    }

    override suspend fun disconnect(): Boolean {
        val connection = gatt ?: return false
        if (!disconnected.isCompleted) connection.disconnect()
        return disconnected.await() == BluetoothGatt.GATT_SUCCESS
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val connection = gatt
        gatt = null
        try {
            connection?.close()
        } finally {
            callbacks.cancel()
            disconnected.cancel()
        }
    }
}
