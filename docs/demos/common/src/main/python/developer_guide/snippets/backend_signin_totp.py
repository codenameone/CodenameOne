# Python twin of backend-signin-totp.
from java.com.codename1.security import Base32, Otp


def snippet(base32Secret):
    # tag::backend-signin-totp[]
    code = Otp.totp(Base32.decode(base32Secret))
    # end::backend-signin-totp[]
