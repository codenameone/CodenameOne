# Python twin of backend-signin-store.
from java.com.codename1.io.oidc import SecureStorageTokenStore


def snippet(client):
    # tag::backend-signin-store[]
    # Encrypted by the platform, read without a prompt.
    client.setTokenStore(SecureStorageTokenStore())

    # Behind Face ID or a fingerprint. Reading the tokens prompts the user.
    client.setTokenStore(SecureStorageTokenStore()
                         .requireBiometrics("Unlock your notes"))

    # Ordinary storage on a platform that has no secure storage.
    client.setTokenStore(SecureStorageTokenStore()
                         .allowPlainStorageFallback(True))
    # end::backend-signin-store[]
