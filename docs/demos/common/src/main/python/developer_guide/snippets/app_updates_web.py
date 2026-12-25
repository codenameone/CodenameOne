# Python twin of app-updates-web (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ToastBar
from java.com.codename1.system import AppUpdates
from java.com.codename1.ui import CN, FontImage


def snippet():
    # tag::app-updates-web[]
    # In start(): a new version that was ready before is announced after start() returns.
    def on_message(evt):
        if evt.getMessage() == "cn1-update-ready":
            ToastBar.showMessage("A new version is ready. Tap here to load it.",
                                 FontImage.MATERIAL_SYSTEM_UPDATE, 20000,
                                 lambda tap: AppUpdates.startUpdate(True))
    CN.addMessageListener(on_message)
    # end::app-updates-web[]
