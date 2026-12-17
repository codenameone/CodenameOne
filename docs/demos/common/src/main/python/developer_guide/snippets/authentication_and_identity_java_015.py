# Python twin of authentication-and-identity-java-015.
from java.com.codename1.io import AccessToken, Oauth2


def snippet():
    # tag::authentication-and-identity-java-015[]
    oauth = Oauth2(
        "https://provider.example.com/oauth2/authorize",
        "CLIENT_ID",
        "https://example.com/callback",
        "openid email",
        "https://provider.example.com/oauth2/token",
        "CLIENT_SECRET")

    def on_authenticated(e):
        if isinstance(e.getSource(), AccessToken):
            t = e.getSource()
            # null

    oauth.showAuthentication(on_authenticated)
    # end::authentication-and-identity-java-015[]
