# Python twin of biometric-authentication-java-004.
from java.com.codename1.security import AuthenticationOptions, Biometrics


def snippet():
    # tag::biometric-authentication-java-004[]
    Biometrics.getInstance().authenticate(AuthenticationOptions()
            .setReason("Authorize transfer")  # iOS localizedReason; Android title fallback
            .setTitle("Confirm payment")  # Android only
            .setSubtitle("Stripe charge $25.00")  # Android only
            .setNegativeButtonText("Cancel")  # Android only
            .setBiometricOnly(True)  # reject PIN / passcode fallback
            .setSensitiveTransaction(True))  # request class-3 ("strong") biometric (Android 30+)
    # end::biometric-authentication-java-004[]
