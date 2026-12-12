# Python twin of bluetooth-java-005.
from java.com.codename1.bluetooth import Bluetooth
from java.com.codename1.ui import CN


def snippet(peripheral, psm):
    # tag::bluetooth-java-005[]
    if not Bluetooth.getInstance().isL2capSupported():
        return

    def on_channel(channel, err):
        if err is not None:
            return

        # the streams block -- always consume them off the EDT
        def io():
            try:
                out = channel.getOutputStream()
                out.write(bytes([1, 2, 3]))
                out.flush()
                inp = channel.getInputStream()
                buffer = bytes(4096)
                size = inp.read(buffer)
                # process the response...
            except OSError:
                # transport failure
                pass
            finally:
                try:
                    channel.close()
                except OSError:
                    pass

        CN.startThread(io, "L2CAP IO").start()

    peripheral.openL2capChannel(psm, True).onResult(on_channel)

    # the peripheral side listens and publishes its PSM to centrals
    def on_server(server, serverErr):
        if serverErr is None:
            assignedPsm = server.getPsm()
            # advertise assignedPsm through a GATT characteristic,
            # then server.accept() incoming channels

    Bluetooth.getInstance().getLE().openL2capServer(True).onResult(on_server)
    # end::bluetooth-java-005[]
