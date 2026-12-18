# Python twin of authentication-and-identity-java-022.
from java.com.codename1.io.oidc import OidcClient, OidcConfiguration


def snippet():
    # tag::authentication-and-identity-java-022[]
    cfg = (OidcConfiguration.newBuilder()
           .authorizationEndpoint("https://provider.example.com/oauth2/authorize")
           .tokenEndpoint("https://provider.example.com/oauth2/token")
           .build())
    # An installed app cannot keep a secret, so it is a public client: no
    # client secret, and PKCE -- which OidcClient applies to every flow --
    # is what protects the code exchange. The redirect has to come back to
    # the app, so it is a custom scheme rather than an https URL.
    client = (OidcClient.create(cfg)
              .setClientId("CLIENT_ID")
              .setRedirectUri("com.example.app:/oauth2redirect")
              .setScopes("openid", "email"))

    def on_tokens(t):
        legacy = t.toAccessToken()  # for code that still expects AccessToken

    client.authorize().ready(on_tokens)
    # end::authentication-and-identity-java-022[]
