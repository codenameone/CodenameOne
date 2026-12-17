# Python twin of authentication-and-identity-java-019.
from java.com.codename1.social import FirebaseAuth, GoogleConnect


def snippet():
    # tag::authentication-and-identity-java-019[]
    clientId = "YOUR_IOS_OR_ANDROID_CLIENT_ID.apps.googleusercontent.com"
    redirectUri = "com.example.app:/oauth2redirect"
    # without the api key every FirebaseAuth call fails before it is sent
    FirebaseAuth.getInstance().withApiKey("YOUR_FIREBASE_WEB_API_KEY")

    def on_firebase_user(u):
        # Firebase user is now signed in.
        pass

    def on_google_tokens(g):
        (FirebaseAuth.getInstance().signInWithIdpIdToken(g.getIdToken(), "google.com")
             .ready(on_firebase_user))

    (GoogleConnect.getInstance().signIn(clientId, redirectUri, "openid", "email")
         .ready(on_google_tokens))
    # end::authentication-and-identity-java-019[]
