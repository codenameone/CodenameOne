# Python twin of vault-report (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.vault import Protection, ProtectionReport


def snippet(vault):
    # tag::vault-report[]
    report = vault.protection()
    if report.answer(Protection.HARDWARE_BACKED) == ProtectionReport.UNKNOWN:
        # Not "no". This platform will not say, and a screen that rendered that as "no"
        # would understate an authenticator that does use a secure element.
        return "Encrypted on this device; hardware backing could not be confirmed."
    return ("Encrypted with a hardware-backed key."
            if report.provides(Protection.HARDWARE_BACKED)
            else "Encrypted with a software key.")
    # end::vault-report[]
