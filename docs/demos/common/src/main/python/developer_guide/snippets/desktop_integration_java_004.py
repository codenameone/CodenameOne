# Python twin of desktop-integration-java-004 (Desktop-Integration.asciidoc).
from java.com.codename1.notifications import LocalNotification
from java.com.codename1.ui import Display
from java.java.lang import System


def snippet():
    # tag::desktop-integration-java-004[]
    n = LocalNotification()
    n.setId("reminder-1")
    n.setAlertTitle("Reminder")
    n.setAlertBody("Your export has finished.")

    # fire in 5 seconds, no repeat
    Display.getInstance().scheduleLocalNotification(
            n, System.currentTimeMillis() + 5000, LocalNotification.REPEAT_NONE)
    # end::desktop-integration-java-004[]
