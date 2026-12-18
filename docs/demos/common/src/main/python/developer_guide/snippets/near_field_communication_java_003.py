# Python twin of near-field-communication-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.nfc import NfcReadOptions, TagType


def snippet(nfc):
    # tag::near-field-communication-java-003[]
    options = NfcReadOptions().setTechFilter(TagType.NFC_F).setFelicaSystemCodes("0003", "8008")
    nfc.readTag(options)
    # end::near-field-communication-java-003[]
