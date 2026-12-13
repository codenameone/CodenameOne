# Python twin of shield-custom-signal (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.shield import AppShield, ShieldSignal, ShieldSignals


def snippet(requireStepUpAuth):
    # tag::shield-custom-signal[]
    # Severity is 0-100. The service applies the policy; the client only reports.
    ShieldSignals.add("serverStateMismatch", 60,
            "balance disagreed with the ledger after a retry")

    # The framework's own detections arrive the same way.
    for s in AppShield.getSignals():
        if ShieldSignal.HOOK.equals(s.getId()):
            requireStepUpAuth()
    # end::shield-custom-signal[]
