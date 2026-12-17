# Python twin of authentication-and-identity-java-017.
from java.com.codename1.social import GoogleConnect


def snippet():
    # tag::authentication-and-identity-java-017[]
    def on_tokens(t):
        email = t.getEmail()
        idToken = t.getIdToken()

    GoogleConnect.getInstance().signIn(
        # the iOS or Android client for a native build; the Web client
        # belongs with an https redirect, in the simulator or web port
        "YOUR_IOS_OR_ANDROID_CLIENT_ID.apps.googleusercontent.com",
        "com.example.app:/oauth2redirect",
        "openid", "email", "profile"
    ).ready(on_tokens)
    # end::authentication-and-identity-java-017[]
