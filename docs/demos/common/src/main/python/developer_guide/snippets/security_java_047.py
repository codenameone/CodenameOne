# Python twin of security-java-047 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import DeviceIntegrity, SecureKeyboard
from java.com.codename1.ui import TextArea, TextField


def snippet():
    # tag::security-java-047[]
    # A card number is not a password, so iOS would hand it to the user's keyboard.
    # SENSITIVE keeps it out of the keyboard's suggestions and learned words,
    # without masking the digits the way PASSWORD would.
    card = TextField("", "Card number", 19,
            TextArea.NUMERIC | TextArea.SENSITIVE)
    # On iOS, refuse third-party keyboards in this app altogether.
    # Returns false on Android, where only SecureKeyboard can avoid them.
    if not DeviceIntegrity.setThirdPartyKeyboardsAllowed(False):
        if DeviceIntegrity.isThirdPartyKeyboardActive(DeviceIntegrity.wellKnownKeyboards()):
            SecureKeyboard.install(card)
    # end::security-java-047[]
