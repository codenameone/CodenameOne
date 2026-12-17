# Python twin of backend-signin-unverified.


def snippet(client):
    # tag::backend-signin-unverified[]
    # Only for a provider whose ID tokens this platform can't verify.
    client.setVerifyIdTokenSignature(False)
    # end::backend-signin-unverified[]
