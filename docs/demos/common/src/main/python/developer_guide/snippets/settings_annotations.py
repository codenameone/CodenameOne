# Python twin of settings-annotations.
from java.com.codename1.io import Log
from java.com.codename1.settings import Settings


def snippet():
    # tag::settings-annotations[]
    (Settings.group("Display")
            .bool("darkMode", "Dark mode", False)
            .describe("Use dark colors throughout the app")
            .integer("fontSize", "Font size", 14, 10, 24))
    Settings.get("fontSize").setRequiresRestart(True)

    (Settings.group("Developer")
            .debug()
            .choice("server", "Server", "production", "production", "staging", "local")
            .action("dumpLog", "Dump log", lambda: Log.sendLogAsync()))
    # end::settings-annotations[]
