# Python twin of backend-signin-passkey-register.
from java.com.codename1.io.rest import Rest
from java.com.codename1.io.webauthn import PublicKeyCredentialCreationOptions, WebAuthnClient


def snippet(SERVER, show):
    # tag::backend-signin-passkey-register[]
    # The user is signed in, so the authorizer's token goes with both requests.
    options = Rest.post(SERVER + "/webauthn/register/options").getAsString().getResponseData()
    (WebAuthnClient.getInstance()
         .create(PublicKeyCredentialCreationOptions.fromJson(options))
         .ready(lambda credential: (Rest.post(SERVER + "/webauthn/register")
                                    .queryParam("label", "My phone")
                                    .jsonContent()
                                    .body(credential.toJson())
                                    .fetchAsString(lambda r: show(r)))))
    # end::backend-signin-passkey-register[]
