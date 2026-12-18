# Python twin of vault-device-bound (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.vault import UnlockPolicy, Vault, VaultOptions


def snippet(password, mustNotLeaveThisDevice, offerPasswordOnly):
    # tag::vault-device-bound[]
    options = (VaultOptions()
               .policy(UnlockPolicy.REQUIRE_USER_VERIFICATION))
    if mustNotLeaveThisDevice:
        # Excludes security keys and every synced passkey. Enrolment fails with
        # POLICY_NOT_MET where no authenticator can meet it, so have a fallback.
        options.requireDeviceBoundPasskey()
    vault = Vault.named("payments").configure(options)
    vault.enroll(password, options).except_(lambda failure: offerPasswordOnly())
    # end::vault-device-bound[]
