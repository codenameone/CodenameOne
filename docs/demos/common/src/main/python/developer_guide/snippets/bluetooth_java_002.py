# Python twin of bluetooth-java-002.
from java.com.codename1.bluetooth import BluetoothUuid


def snippet(peripheral, updateHeartRateLabel):
    # tag::bluetooth-java-002[]
    measurement = peripheral.getCharacteristic(
            BluetoothUuid.fromShort(0x180D),
            BluetoothUuid.fromShort(0x2A37))
    if measurement is not None and measurement.canRead():
        def on_read(data, err):
            if err is None:
                # raw bytes, delivered on the EDT
                updateHeartRateLabel(data[1] & 0xFF)

        measurement.read().onResult(on_read)

    controlPoint = peripheral.getCharacteristic(
            BluetoothUuid.fromShort(0x180D),
            BluetoothUuid.fromShort(0x2A39))
    if controlPoint is not None and controlPoint.canWrite():
        def on_write(acknowledged, err):
            # resolves once the peripheral acknowledged the write
            pass

        controlPoint.write(bytes([1])).onResult(on_write)
    # end::bluetooth-java-002[]
