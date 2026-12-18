# Python twin of bluetooth-java-001.
from java.com.codename1.bluetooth import Bluetooth, BluetoothPermission, BluetoothUuid
from java.com.codename1.bluetooth.le import ScanFilter, ScanSettings


def snippet():
    # tag::bluetooth-java-001[]
    bt = Bluetooth.getInstance()
    if not bt.isLeSupported():
        # hide the feature on ports without BLE
        return

    def on_permissions(granted, permissionErr):
        if permissionErr is not None or not granted:
            return
        settings = (ScanSettings()
                .addFilter(ScanFilter()
                        .setServiceUuid(BluetoothUuid.fromShort(0x180D))
                        .setNamePrefix("Polar")))
        scan = [None]

        def on_sighting(sighting):
            scan[0].stop()

            def on_connect(peripheral, connectErr):
                if connectErr is not None:
                    return

                def on_services(services, discoverErr):
                    # the GATT database is ready -- see the
                    # following sections
                    pass

                peripheral.discoverServices().onResult(on_services)

            sighting.getPeripheral().connect().onResult(on_connect)

        scan[0] = bt.getLE().startScan(settings, on_sighting)

    bt.requestPermissions(BluetoothPermission.SCAN, BluetoothPermission.CONNECT).onResult(on_permissions)
    # end::bluetooth-java-001[]
