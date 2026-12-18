# Python twin of shield-confirm-attestation (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import DeviceIntegrity


def snippet(keyId):
    # tag::shield-confirm-attestation[]
    # iOS App Attest is attest-once, assert-many: the FIRST token carries the public
    # key, every later one is an assertion naming it. Call this once your backend
    # has stored that key, or a device whose registration call was lost keeps
    # sending assertions for a key the server never saw.
    DeviceIntegrity.confirmAttestation(keyId)
    # end::shield-confirm-attestation[]
