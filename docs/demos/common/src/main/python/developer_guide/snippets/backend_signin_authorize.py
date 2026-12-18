# Python twin of backend-signin-authorize.
from java.com.codename1.io.oidc import OidcClient, SecureStorageTokenStore


def snippet(showNotes, showSignInFailed):
    client = None
    # tag::backend-signin-authorize[]
    def on_discovered(discovered):
        nonlocal client
        client = (discovered
                  .setClientId("notes-app")
                  .setRedirectUri("com.example.notes:/oauth2redirect")
                  .setScopes("openid", "profile", "notes.read")
                  .setTokenStore(SecureStorageTokenStore()))
        (client.authorize()
               .ready(lambda tokens: showNotes())
               .except_(lambda err: showSignInFailed(err)))

    OidcClient.discover("https://api.example.com").ready(on_discovered)
    # end::backend-signin-authorize[]
