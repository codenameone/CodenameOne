# Python twin of permissionPrompt (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::permissionPrompt[]
    Display.getInstance().setProperty(
        "android.permission.READ_CONTACTS",
        "MyCoolChatApp needs access to your contacts so we can show you which of your friends already have MyCoolChatApp installed")
    # end::permissionPrompt[]
