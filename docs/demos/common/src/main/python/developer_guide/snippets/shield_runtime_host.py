# Python twin of shield-runtime-host (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.shield import AppShield, HostPolicy


def snippet(region):
    # tag::shield-runtime-host[]
    # Exact host or a "*." wildcard, resolved the way the configured ones are:
    # the most specific rule wins, and a runtime registration beats a configured
    # one for the same pattern.
    AppShield.addProtectedHost(region + ".api.mybank.example", HostPolicy.ENFORCED)
    AppShield.addProtectedHost("*.cdn.mybank.example", HostPolicy.PROTECTED)
    # end::shield-runtime-host[]
