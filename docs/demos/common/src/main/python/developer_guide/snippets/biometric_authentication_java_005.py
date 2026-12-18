# Python twin of biometric-authentication-java-005.
from java.com.codename1.security import BiometricPromptType, Biometrics


def snippet():
    # tag::biometric-authentication-java-005[]
    promptType = Biometrics.getInstance().getPromptType()
    if promptType == BiometricPromptType.FINGERPRINT:
        signInLabel = "Sign in with fingerprint"
    elif promptType == BiometricPromptType.FACE:
        signInLabel = "Sign in with face"
    elif promptType == BiometricPromptType.BIOMETRICS:
        signInLabel = "Sign in with biometrics"
    else:
        signInLabel = None  # NONE: offer the password only
    # end::biometric-authentication-java-005[]
