# Python twin of notifications-and-background-execution-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.notifications import LocalNotification
from java.com.codename1.ui import Display
from java.java.lang import System


def snippet():
    # tag::notifications-and-background-execution-java-002[]
    n = (LocalNotification()
            .setChannelId("messages")  # Android channel (see below)
            .setGroup("chat-42")  # bundle related notifications
            .setProgress(100, 40)  # determinate progress bar (Android)
            .setTimeSensitive(True))  # break through Focus / elevated importance
    n.setId("msg-42")
    n.setAlertTitle("New message")
    n.setAlertBody("Tap to reply")
    n.addAction("open", "Open")
    n.addInputAction("reply", "Reply", "Type a message", "Send")  # inline quick reply
    Display.getInstance().scheduleLocalNotification(n, System.currentTimeMillis() + 1000,
            LocalNotification.REPEAT_NONE)
    # end::notifications-and-background-execution-java-002[]
