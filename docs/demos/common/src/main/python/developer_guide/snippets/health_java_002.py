# Python twin of health-java-002 (Health.asciidoc).
from java.com.codename1.health import Health, HealthAuthorizationStatus, HealthDataType, HealthTimeRange


def snippet():
    # tag::health-java-002[]
    store = Health.getInstance().getStore()

    # Write authorization is answerable on both platforms.
    write = store.getWriteAuthorizationStatus(HealthDataType.BODY_MASS)

    # Read authorization is NOT. On iOS this is always UNKNOWN, by design.
    read = store.getReadAuthorizationStatus(HealthDataType.STEPS)
    if read == HealthAuthorizationStatus.UNKNOWN:
        # The only honest probe: ask whether any data actually came back.
        def on_data(hasData, err):
            if err is None and not hasData.booleanValue():
                # Denied OR genuinely empty -- indistinguishable.
                # Say "no data available", never "you denied access".
                Health.getInstance().openHealthSettings()

        store.hasAnyData(HealthDataType.STEPS, HealthTimeRange.lastDays(7)).onResult(on_data)
    # end::health-java-002[]
