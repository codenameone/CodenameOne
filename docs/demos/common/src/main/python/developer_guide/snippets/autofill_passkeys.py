# Python twin of autofill-passkeys (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io.rest import Rest
from java.com.codename1.io.webauthn import PublicKeyCredentialRequestOptions, WebAuthnClient
from java.com.codename1.ui import AutofillHint, Form
from java.com.codename1.ui.layouts import BoxLayout


class SignInScreen:
    def __init__(self):
        self.pending_passkey = None

    # tag::autofill-passkeys[]
    def offer_passkeys(self, user):
        # The username field lists passkeys beside saved passwords.
        user.setAutofillHint(AutofillHint.withPasskeys(AutofillHint.USERNAME))
        if not WebAuthnClient.isConditionalSupported():
            return  # keep a "Sign in with a passkey" button that calls get()
        r = Rest.post("https://api.example.com/passkey/sign-in/options").getAsString()
        options = PublicKeyCredentialRequestOptions.fromJson(r.getResponseData())
        self.pending_passkey = WebAuthnClient.getInstance().getConditional(options)

        def on_credential(credential):
            (Rest.post("https://api.example.com/passkey/sign-in/verify").jsonContent()
             .body(credential.toJson()).getAsJsonMap())
            Form("Home", BoxLayout.y()).show()

        self.pending_passkey.ready(on_credential)

    # Call when the sign-in form is left: it ends the pending request.
    def leave_sign_in(self):
        if self.pending_passkey is not None:
            self.pending_passkey.cancel(False)
            self.pending_passkey = None
    # end::autofill-passkeys[]
