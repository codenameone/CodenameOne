# Python twin of app-otel-relay (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.system import Lifecycle
from java.com.codename1.telemetry import Telemetry, TelemetryConfig


def snippet():
    # tag::app-otel-relay[]
    # The Java annotation is read at build time. Here the same settings are
    # passed to install from the Lifecycle's init, which runs once at start.
    class ShopApp(Lifecycle):
        def init(self, context):
            super().init(context)
            Telemetry.install(TelemetryConfig()
                              .relay("https://api.example.com")
                              .serviceName("shop-app"))
    # end::app-otel-relay[]
