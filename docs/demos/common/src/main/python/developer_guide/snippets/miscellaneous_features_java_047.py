# Python twin of miscellaneous-features-java-047.
from java.com.codename1.location import GeofenceListener
from java.com.codename1.notifications import LocalNotification
from java.com.codename1.ui import Dialog, Display
from java.java.lang import System


# tag::miscellaneous-features-java-047[]
class GeofenceListenerImpl(GeofenceListener):
    def onExit(self, fence_id):
        pass

    def onEntered(self, fence_id):
        if Display.getInstance().isMinimized():
            # backgrounded, so there is no form to show a dialog on
            ln = LocalNotification()
            ln.setId("geofence-welcome")
            ln.setAlertTitle("Welcome")
            ln.setAlertBody("Thanks for arriving!")
            Display.getInstance().scheduleLocalNotification(
                ln, System.currentTimeMillis() + 10, LocalNotification.REPEAT_NONE)
        else:
            Display.getInstance().callSerially(
                lambda: Dialog.show("Welcome", "Thanks for arriving", "OK", None))
# end::miscellaneous-features-java-047[]
