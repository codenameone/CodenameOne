# Python twin of authentication-and-identity-java-021.
from java.com.codename1.io.webauthn import PublicKeyCredentialCreationOptions, PublicKeyCredentialRequestOptions, WebAuthnClient, WebAuthnException


def snippet(startPasskeyRegistration, finishPasskeyRegistration, startPasskeySignIn,
            finishPasskeySignIn, currentUserId):
    # tag::authentication-and-identity-java-021[]
    # Registration -- enroll a new passkey
    challengeJson = startPasskeyRegistration(currentUserId)  # PublicKeyCredentialCreationOptionsJSON
    opts = PublicKeyCredentialCreationOptions.fromJson(challengeJson)

    def on_created(cred):
        finishPasskeyRegistration(cred.toJson())  # server verifies + persists

    def on_create_error(err):
        if isinstance(err, WebAuthnException):
            code = err.getError()
            # "NotAllowedError" -- user dismissed the sheet
            # "not_supported"   -- platform lacks a passkey impl
            # ... etc.

    (WebAuthnClient.getInstance().create(opts)
         .ready(on_created)
         .except_(on_create_error))

    # Sign-in -- assert with an existing passkey
    requestJson = startPasskeySignIn()  # PublicKeyCredentialRequestOptionsJSON

    def on_asserted(cred):
        finishPasskeySignIn(cred.toJson())  # server verifies signature

    (WebAuthnClient.getInstance()
         .get(PublicKeyCredentialRequestOptions.fromJson(requestJson))
         .ready(on_asserted))
    # end::authentication-and-identity-java-021[]
