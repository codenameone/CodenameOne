# Python twin of near-field-communication-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.nfc import ApduResponse, NfcReadOptions, TagType


def snippet(nfc, myAid, myCommandApdu):
    # tag::near-field-communication-java-002[]
    def on_tag(tag, err):
        if err is not None:
            return
        iso = tag.getIsoDep()
        if iso is None:
            return

        def on_response(resp, e):
            if ApduResponse.isSuccess(resp):
                body = ApduResponse.body(resp)
                # application-specific parsing

        iso.transceive(myCommandApdu).onResult(on_response)

    nfc.readTag(NfcReadOptions()
            .setTechFilter(TagType.ISO_DEP)
            .setIsoSelectAids(myAid)).onResult(on_tag)
    # end::near-field-communication-java-002[]
