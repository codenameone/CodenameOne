# Python twin of biometric-authentication-java-001.
from java.com.codename1.security import BiometricError, Biometrics


def snippet():
    # tag::biometric-authentication-java-001[]
    b = Biometrics.getInstance()
    if not b.canAuthenticate():
        # Fall back to password
        return

    def on_result(success, err):
        if err is not None:
            code = err.getError()
            if code == BiometricError.USER_CANCELED:
                pass  # user dismissed the prompt
            elif code == BiometricError.LOCKED_OUT:
                pass  # too many bad attempts
            elif code == BiometricError.NOT_ENROLLED:
                pass  # prompt the user to enrol in Settings
            else:
                pass  # generic failure
        else:
            # Authenticated. Continue with the gated action.
            pass

    b.authenticate("Unlock your account").onResult(on_result)
    # end::biometric-authentication-java-001[]
