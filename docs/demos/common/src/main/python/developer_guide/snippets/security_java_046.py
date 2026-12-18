# Python twin of security-java-046 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import DeviceIntegrity, SecureKeyboard
from java.com.codename1.ui import TextArea, TextField


def snippet():
    # tag::security-java-046[]
    pin = TextField("", "PIN", 6, TextArea.NUMERIC | TextArea.PASSWORD)
    # A keyboard the user installed sees every keystroke typed into any app.
    # Route this field through the app's own keyboard instead.
    # Gboard, SwiftKey and Samsung Keyboard are accepted even when installed from a store.
    if DeviceIntegrity.isThirdPartyKeyboardActive(DeviceIntegrity.wellKnownKeyboards()):
        keyboard = SecureKeyboard.install(pin)
        # Move the digits each time it opens, so logged touch positions reveal nothing.
        keyboard.setScrambled(True)
    # end::security-java-046[]
