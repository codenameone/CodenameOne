# Python twin of notifications-and-background-execution-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.notifications import NotificationChannelBuilder


def snippet():
    # tag::notifications-and-background-execution-java-003[]
    NotificationChannelBuilder("messages", "Messages") \
        .description("Incoming chat messages") \
        .importance(NotificationChannelBuilder.IMPORTANCE_HIGH) \
        .sound("/notification_sound_ping.mp3") \
        .enableVibration(True) \
        .lightColor(0xff0000) \
        .register()
    # end::notifications-and-background-execution-java-003[]
