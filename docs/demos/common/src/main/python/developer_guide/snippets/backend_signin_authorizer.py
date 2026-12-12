# Python twin of backend-signin-authorizer.
from java.com.codename1.io.oidc import OidcRequestAuthorizer


def snippet(client, showSignIn, showNotes):
    # tag::backend-signin-authorizer[]
    authorizer = OidcRequestAuthorizer(client).install("https://api.example.com")
    authorizer.addSignInRequiredListener(lambda source, reason: showSignIn())

    def on_saved(saved):
        if saved is None:
            showSignIn()
        else:
            showNotes()

    authorizer.load().ready(on_saved)
    # end::backend-signin-authorizer[]
