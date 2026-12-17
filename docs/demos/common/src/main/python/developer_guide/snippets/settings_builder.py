# Python twin of settings-builder.
from java.com.codename1.settings import Settings
from java.java.lang import IllegalStateException


def snippet():
    # tag::settings-builder[]
    def crash():
        raise IllegalStateException("Test crash from the settings screen")

    (Settings.group("Display")
            .bool("darkMode", "Dark mode", False)
            .describe("Use dark colors throughout the app")
            .integer("fontSize", "Font size", 14, 10, 24)
            .choice("startScreen", "Start screen", "Notes", "Notes", "Folders", "Search"))
    (Settings.group("Sync")
            .bool("cellular", "Sync over cellular", True)
            .describe("Turn off to sync on Wi-Fi only")
            .advanced()
            .integer("syncInterval", "Sync interval (minutes)", 15, 5, 120))
    (Settings.group("Developer")
            .debug()
            .choice("server", "Server", "production", "production", "staging", "local")
            .bool("verboseLog", "Verbose logging", False)
            .action("crash", "Crash now", crash))
    # end::settings-builder[]
