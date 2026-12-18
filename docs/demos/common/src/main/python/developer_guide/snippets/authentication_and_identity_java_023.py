# Python twin of authentication-and-identity-java-023.
from java.com.codename1.io import Log
from java.com.codename1.io.oidc import OidcClient


def snippet():
    # tag::authentication-and-identity-java-023[]
    def on_discovered(client):
        (client.setClientId("CLIENT_ID")
               # Same public-client rules as the sample above: the
               # redirect has to be the custom scheme the app
               # registers, or the browser never hands control back.
               .setRedirectUri("com.example.app:/oauth2redirect")
               .setScopes("openid", "email"))
        client.authorize().ready(lambda tokens: Log.p("signed in"))

    OidcClient.discover("https://provider.example.com").ready(on_discovered)
    # end::authentication-and-identity-java-023[]
