# Python twin of app-updates-level (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.system import AppUpdates


def snippet():
    # tag::app-updates-level[]
    def on_checked(info):
        if info.getLevel() == AppUpdates.LEVEL_AVAILABLE:
            # show a quiet "update" badge that calls AppUpdates.openStore()
            pass
    AppUpdates.check(on_checked)
    # end::app-updates-level[]
