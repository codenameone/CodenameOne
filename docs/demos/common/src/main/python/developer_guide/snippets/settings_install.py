# Python twin of settings-install.
from java.com.codename1.settings import DebugUnlock, Settings
from java.com.codename1.ui import Form


def snippet():
    # tag::settings-install[]
    mainForm = Form("Notes")
    Settings.setDebugUnlock(DebugUnlock.tapSequence(7).withPasscode("4321"))
    Settings.install(mainForm)
    mainForm.show()
    # end::settings-install[]
