# Python twin of vault-unlock (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.vault import Vault


def snippet(password):
    # tag::vault-unlock[]
    vault = Vault.named("notes")
    vault.unlockRemembered().except_(
            lambda notRemembered: vault.unlockWithPassword(password).except_(
                    lambda wrong: Log.p("that password did not open the vault")))
    # end::vault-unlock[]
