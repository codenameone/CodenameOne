# Python twin of backend-signin-passkey.
from java.com.codename1.io.rest import Rest
from java.com.codename1.io.webauthn import PublicKeyCredentialRequestOptions, WebAuthnClient
from java.java.lang import Boolean


def snippet(SERVER, showNotes):
    # tag::backend-signin-passkey[]
    options = Rest.post(SERVER + "/webauthn/authenticate/options").getAsString().getResponseData()

    def on_answer(r):
        if Boolean.TRUE.equals(r.getResponseData().get("authenticated")):
            # The answer set the session cookie, and later requests send it.
            showNotes()

    (WebAuthnClient.getInstance()
         .get(PublicKeyCredentialRequestOptions.fromJson(options))
         .ready(lambda credential: (Rest.post(SERVER + "/login/webauthn")
                                    .jsonContent()
                                    .useBoolean(True)
                                    .body(credential.toJson())
                                    .fetchAsJsonMap(on_answer))))
    # end::backend-signin-passkey[]
