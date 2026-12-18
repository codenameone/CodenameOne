# Python twin of notifications-and-background-execution-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.notifications import NotificationPermissionRequest
from java.com.codename1.ui import Display


def snippet():
    # tag::notifications-and-background-execution-java-001[]
    req = (NotificationPermissionRequest()
            .provisional(True)  # iOS: deliver quietly without an explicit prompt
            .timeSensitive(True))  # iOS: allow the time-sensitive interruption level

    def on_result(result):
        if result.isGranted():
            pass  # schedule notifications
        level = result.getAuthorizationLevel()

    Display.getInstance().requestNotificationPermission(req, on_result)
    # end::notifications-and-background-execution-java-001[]
