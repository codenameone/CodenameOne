# Python twin of backend-signin-device.
from java.com.codename1.io.oidc import OidcException


def snippet(client, showCode, showNotes, showSignInFailed, showCodeExpired):
    # tag::backend-signin-device[]
    def on_device(device):
        showCode(device.getUserCode(), device.getVerificationUri())
        waiting = client.pollDeviceToken(device)
        waiting.ready(lambda tokens: showNotes())

        def on_error(err):
            if isinstance(err, OidcException) and OidcException.EXPIRED_TOKEN.equals(err.getError()):
                showCodeExpired()
            else:
                showSignInFailed(err)

        waiting.except_(on_error)

    client.requestDeviceAuthorization().ready(on_device)
    # end::backend-signin-device[]
