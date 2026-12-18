# Python twin of app-otel-run (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.telemetry import Telemetry


def snippet(cart):
    # tag::app-otel-run[]
    Telemetry.run("checkout", lambda: cart.submit())
    # end::app-otel-run[]
