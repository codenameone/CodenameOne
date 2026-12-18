# Python twin of desktop-show-notification (Desktop-Integration.asciidoc).
from java.com.codename1.desktop import DesktopNotifications


def snippet():
    # tag::desktop-show-notification[]
    if DesktopNotifications.isSupported():
        DesktopNotifications.show("sync-done", "Sync finished", "42 files are up to date")
    # end::desktop-show-notification[]
