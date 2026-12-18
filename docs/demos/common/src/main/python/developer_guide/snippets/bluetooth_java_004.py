# Python twin of bluetooth-java-004.
from java.com.codename1.bluetooth import Bluetooth, BluetoothUuid
from java.com.codename1.bluetooth.gatt import GattCharacteristic
from java.com.codename1.bluetooth.le.server import (AdvertiseData, AdvertiseSettings,
        GattLocalCharacteristic, GattLocalService, GattServerAdapter)


def snippet():
    # tag::bluetooth-java-004[]
    bt = Bluetooth.getInstance()
    if not bt.isPeripheralModeSupported():
        return None
    status = GattLocalCharacteristic(
            BluetoothUuid.fromShort(0x2A37),
            GattCharacteristic.PROPERTY_READ
                    | GattCharacteristic.PROPERTY_NOTIFY,
            GattLocalCharacteristic.PERMISSION_READ).setValue(bytes([0, 72]))
    service = (GattLocalService(BluetoothUuid.fromShort(0x180D))
            .addCharacteristic(status))

    class _Server(GattServerAdapter):
        def centralConnected(self, central):
            # a central connected to this device
            pass

        def characteristicWriteRequest(self, request):
            # handle the written bytes, then acknowledge
            if request.isResponseRequired():
                request.respond()

    def on_server(server, err):
        if err is not None:
            return

        def on_advertising(advertisement, advErr):
            # broadcasting; keep the handle and stop() it when done
            pass

        def on_added(added, addErr):
            if addErr is not None:
                return
            bt.getLE().startAdvertising(
                    AdvertiseSettings(),
                    AdvertiseData()
                            .addServiceUuid(BluetoothUuid.fromShort(0x180D))
                            .setIncludeDeviceName(True),
                    None).onResult(on_advertising)
            # push a new value to every subscribed central
            server.notifyValue(status, bytes([0, 80]))

        server.addService(service).onResult(on_added)

    bt.getLE().openGattServer(_Server()).onResult(on_server)
    # end::bluetooth-java-004[]
    return None
