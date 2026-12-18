# Python twin of app-otel-install (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.telemetry import Telemetry, TelemetryConfig


def snippet():
    # tag::app-otel-install[]
    Telemetry.install(TelemetryConfig()
            .relay("https://api.example.com")
            .serviceName("shop-app")
            .sampleRatio(0.2))
    # end::app-otel-install[]
