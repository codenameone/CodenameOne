# Python twin of vault-require (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.vault import Protection, UnlockPolicy, Vault, VaultError, VaultException, VaultOptions


def snippet(password):
    # tag::vault-require[]
    options = (VaultOptions()
               .policy(UnlockPolicy.REMEMBER_DEVICE)
               .require(Protection.OS_PROTECTED))
    vault = Vault.named("payments").configure(options)

    def onFailure(failure):
        if isinstance(failure, VaultException) and failure.getError() == VaultError.POLICY_NOT_MET:
            # The browser reaches this: there is no OS key store in a page. Offer the
            # session-only policy instead of pretending the requirement was met.
            Log.p("this device cannot hold the key in the OS key store")

    vault.enroll(password, options).except_(onFailure)
    # end::vault-require[]
