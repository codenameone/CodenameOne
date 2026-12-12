# Python twin of bluetooth-java-003.
from java.com.codename1.bluetooth import BluetoothUuid


def snippet(peripheral, updateHeartRateLabel):
    # tag::bluetooth-java-003[]
    measurement = peripheral.getCharacteristic(
            BluetoothUuid.fromShort(0x180D),
            BluetoothUuid.fromShort(0x2A37))

    def on_notify(characteristic, data):
        # fires on the EDT for every notification while subscribed
        updateHeartRateLabel(data[1] & 0xFF)

    def on_subscribed(armed, err):
        if err is not None:
            # the CCCD write was rejected or the link dropped
            pass

    measurement.subscribe(on_notify).onResult(on_subscribed)

    # later, e.g. when leaving the form:
    measurement.unsubscribe(on_notify)
    # end::bluetooth-java-003[]
