# Python twin of security-java-017 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Boolean
from java.com.codename1.security import DeviceIntegrity, TapjackingPolicy
from java.com.codename1.ui import Dialog


def snippet():
    # tag::security-java-017[]
    # Switch on tapjacking protection once, during startup. BLOCK drops any gesture
    # that begins while another app's window covers the touched point.
    DeviceIntegrity.setTapjackingProtection(TapjackingPolicy.BLOCK)

    # A blocked gesture never reaches your components, so this listener is how the
    # app learns the tap happened. It fires when the state changes, not per touch.
    #
    # Read the state off the event, not from isScreenObscured(). The callback is
    # delivered on the EDT while the state is updated on the platform's input thread,
    # so a busy EDT can let a later clean touch land first -- and re-reading the
    # global state would then skip the warning for the event that caused it.
    def onTapjack(e):
        if Boolean.TRUE.equals(e.getSource()):
            Dialog.show("Security warning",
                    "Another app is drawing over this screen. Close it before continuing.",
                    "OK", None)

    DeviceIntegrity.addTapjackingListener(onTapjack)

    # On a sensitive screen, remove the overlay instead of merely filtering its taps.
    # This is Android 12+ only, and unlike the touch filter it also protects native
    # peer components such as BrowserComponent.
    if DeviceIntegrity.isHideOverlayWindowsSupported():
        DeviceIntegrity.setHideOverlayWindows(True)
    DeviceIntegrity.setSecureScreen(True)
    # end::security-java-017[]
