# Python twin of bluetooth-java-006.
from java.com.codename1.bluetooth import Bluetooth, BluetoothUuid


def snippet():
    # tag::bluetooth-java-006[]
    bt = Bluetooth.getInstance()
    if not bt.isClassicSupported():
        # classic Bluetooth is unavailable -- iOS among others
        return
    classic = bt.getClassic()

    def on_sighting(sighting):
        if sighting.getDevice().getName() == "SerialPrinter":

            def on_connect(connection, err):
                if err is not None:
                    return
                # consume the blocking streams off the EDT, exactly
                # like the L2CAP example

            classic.connect(sighting.getDevice(), BluetoothUuid.SPP, True).onResult(on_connect)

    classic.startDiscovery(on_sighting)

    # accepting incoming SPP clients
    def on_listen(server, err):
        if err is None:

            def on_accept(connection, acceptErr):
                # one client accepted; call accept() again for the next
                pass

            server.accept().onResult(on_accept)

    classic.listen("Codename One SPP", BluetoothUuid.SPP, True).onResult(on_listen)
    # end::bluetooth-java-006[]
