# Python twin of network-connectivity-java-009.
from java.com.codename1.io import Log
from java.com.codename1.io.usb import Usb, UsbDeviceListener


def snippet():
    # tag::network-connectivity-java-009[]
    if not Usb.isSupported():
        return None

    class _Listener(UsbDeviceListener):
        def onDeviceAttached(self, d):
            if d.getVendorId() == 0x0403 and d.getProductId() == 0x6001:
                Usb.requestPermission(d)

        def onDeviceDetached(self, d):
            pass

        def onPermissionResult(self, d, granted):
            if granted:
                try:
                    inp = Usb.openInputStream(d, 0x81)
                    out = Usb.openOutputStream(d, 0x02)
                    try:
                        out.write(b"AT\r\n")
                        buf = bytes(64)
                        n = inp.read(buf)
                        # null
                    finally:
                        inp.close()
                        out.close()
                except OSError as e:
                    Log.e(e)

    Usb.addDeviceListener(_Listener())
    # end::network-connectivity-java-009[]
    return None
