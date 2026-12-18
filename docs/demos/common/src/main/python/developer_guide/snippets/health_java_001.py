# Python twin of health-java-001 (Health.asciidoc).
from java.com.codename1.health import Health, HealthAccess, HealthAvailability, HealthDataType
from java.com.codename1.io import Log


def snippet():
    # tag::health-java-001[]
    health = Health.getInstance()
    availability = health.getAvailability()
    if availability == HealthAvailability.PROVIDER_NOT_INSTALLED or availability == HealthAvailability.PROVIDER_UPDATE_REQUIRED:
        health.openProviderSetup()
        return
    if availability == HealthAvailability.NOT_SUPPORTED:
        return
    store = health.getStore()

    def on_asked(asked, err):
        if err is not None:
            Log.e(err)
            return
        # asked == true means the user has now been ASKED, not that
        # anything was granted. On iOS the sheet completes identically
        # whether they enabled every switch or none.

    store.requestAuthorization(
            HealthAccess.read(HealthDataType.STEPS),
            HealthAccess.read(HealthDataType.HEART_RATE)).onResult(on_asked)
    # end::health-java-001[]
