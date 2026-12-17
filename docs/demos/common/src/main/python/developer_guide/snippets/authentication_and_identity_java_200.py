# Python twin of authentication-and-identity-java-200.
from java.com.codename1.components import ToastBar
from java.com.codename1.social import FirebaseAuth


def snippet(email, password, callMyBackend):
    # tag::authentication-and-identity-java-200[]
    # withApiKey is not optional: without it every call completes its
    # AsyncResource with IllegalStateException instead of reaching
    # Firebase. Do it once, wherever your app initializes.
    auth = FirebaseAuth.getInstance().withApiKey("YOUR_WEB_API_KEY")

    def on_user(user):
        # user.getIdToken() is a Firebase token rather than an OIDC
        # one, and it is a bearer credential: send it to your service,
        # never to the log. Anything written with Log or println ends
        # up in logcat and in device diagnostics.
        callMyBackend(user.getIdToken())

    (auth.signInWithEmailAndPassword(email, password)
         .ready(on_user)
         .except_(lambda err: ToastBar.showErrorMessage(err.getMessage())))
    # end::authentication-and-identity-java-200[]
