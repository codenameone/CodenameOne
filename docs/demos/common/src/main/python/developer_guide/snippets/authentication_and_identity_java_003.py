# Python twin of authentication-and-identity-java-003.
from java.com.codename1.social import AppleSignIn, AppleSignInCallback


# tag::authentication-and-identity-java-003[]
class _AppleCallback(AppleSignInCallback):
    def onSuccess(self, result):
        # result.getIdentityToken()  -- JWT to verify on your server
        # result.getUserId()         -- stable opaque user id, use as PK
        # result.getEmail()          -- may be a real or relay address
        pass

    def onError(self, err):
        pass

    def onCancel(self):
        pass


def sign_in_with_apple():
    AppleSignIn.getInstance().signIn("name email", _AppleCallback())
# end::authentication-and-identity-java-003[]
