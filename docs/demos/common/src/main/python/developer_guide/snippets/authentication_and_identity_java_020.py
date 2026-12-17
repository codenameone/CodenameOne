# Python twin of authentication-and-identity-java-020.
from java.com.codename1.social import FirebaseAuth


def snippet(KEY):
    # tag::authentication-and-identity-java-020[]
    fa = FirebaseAuth.getInstance().withApiKey(KEY)
    if not fa.isSignedIn():
        def on_user(u):
            # u is null if no refresh token was stored
            pass

        fa.refresh().ready(on_user)
    # end::authentication-and-identity-java-020[]
