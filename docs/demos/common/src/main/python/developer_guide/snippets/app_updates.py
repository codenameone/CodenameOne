# Python twin of app-updates (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.system import AppUpdates


def snippet():
    # tag::app-updates[]
    def on_checked(info):
        if info.isUpdateAvailable():
            # false: a flexible update that downloads in the background
            AppUpdates.startUpdate(False)
    AppUpdates.check(on_checked)
    # end::app-updates[]
