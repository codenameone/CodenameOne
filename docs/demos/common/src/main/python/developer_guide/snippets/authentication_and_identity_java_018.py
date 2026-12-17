# Python twin of authentication-and-identity-java-018.
from java.com.codename1.social import FacebookConnect


def snippet():
    # tag::authentication-and-identity-java-018[]
    def on_tokens(t):
        accessToken = t.getAccessToken()  # ID token will be null
        # call https://graph.facebook.com/me with the access token for user data

    FacebookConnect.getInstance().signIn(
        "FB_APP_ID",
        # This flow is for the simulator and the web port, where the
        # response comes back through the browser, so the redirect is an
        # https URL registered with Facebook. A native Android or iOS build
        # registers a custom scheme instead, as the OidcClient samples above
        # do -- match the redirect to the target you are building.
        "https://example.com/oauth2redirect",
        "public_profile", "email"
    ).ready(on_tokens)
    # end::authentication-and-identity-java-018[]
