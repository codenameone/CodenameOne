# Python twin of shield-fail-closed-default (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.shield import AppShield, FailureMode, HostPolicy, ShieldConfig


def snippet():
    # tag::shield-fail-closed-default[]
    AppShield.init(ShieldConfig()
            .defaultFailureMode(FailureMode.CLOSED)
            # Registered the short way, so it picks up the default above.
            .protect("api.mybank.example")
            # And this one opts back out, because an outage here should degrade
            # rather than block the app.
            .protect("images.mybank.example", HostPolicy.PROTECTED))
    # end::shield-fail-closed-default[]
