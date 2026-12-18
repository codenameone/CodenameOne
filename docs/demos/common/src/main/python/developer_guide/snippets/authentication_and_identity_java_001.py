# Python twin of authentication-and-identity-java-001.
from java.com.codename1.io.oidc import OidcClient
from java.java.lang import System


def snippet():
    # tag::authentication-and-identity-java-001[]
    def on_discovered(client):
        (client.setClientId("YOUR_CLIENT_ID")
               .setRedirectUri("com.example.app:/oauth2redirect")
               .setScopes("openid", "email", "profile"))

        def on_tokens(tokens):
            # tokens.getAccessToken() -- bearer for API calls
            # tokens.getIdToken()      -- JWT with user identity claims
            # tokens.getEmail()        -- convenience accessor
            pass

        def on_error(err):
            System.out.println("Sign-in failed: " + str(err.getMessage()))

        client.authorize().ready(on_tokens).except_(on_error)

    OidcClient.discover("https://accounts.google.com").ready(on_discovered)
    # end::authentication-and-identity-java-001[]
