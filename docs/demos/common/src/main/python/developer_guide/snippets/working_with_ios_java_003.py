# Python twin of working-with-ios-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    notificationId = "reminder-1"
    # tag::working-with-ios-java-003[]
    Display.getInstance().cancelLocalNotification(notificationId)
    # end::working-with-ios-java-003[]
