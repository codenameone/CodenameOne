# Python twin of vault-enroll (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.vault import UnlockPolicy, Vault, VaultOptions


def snippet(password, rememberThisDevice):
    # tag::vault-enroll[]
    vault = Vault.named("notes")
    options = (VaultOptions()
               .policy(UnlockPolicy.REMEMBER_DEVICE if rememberThisDevice
                       else UnlockPolicy.SESSION_ONLY)
               .autoLockAfter(5 * 60 * 1000))
    vault.configure(options)
    vault.enroll(password, options).ready(lambda ready: Log.p("vault ready"))
    # end::vault-enroll[]
