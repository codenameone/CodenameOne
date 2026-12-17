# Python twin of health-java-005 (Health.asciidoc).
from java.com.codename1.health import Health, HealthDataType, HealthError, HealthException, HealthQuantity, HealthUnit, QuantitySample, RecordingMethod
from java.com.codename1.io import Log
from java.java.lang import System


def snippet():
    # tag::health-java-005[]
    weight = QuantitySample.create(
            HealthDataType.BODY_MASS,
            HealthQuantity(178.4, HealthUnit.POUND),
            System.currentTimeMillis())
    weight.setRecordingMethod(RecordingMethod.MANUAL_ENTRY)

    def on_written(result, err):
        if isinstance(err, HealthException) and err.getError() == HealthError.UNAUTHORIZED:
            Health.getInstance().openHealthSettings()
            return
        if result is not None and result.hasRejections():
            # A batch can partially succeed; surface what was dropped
            # rather than discarding it silently.
            for reason in result.getRejections():
                Log.p("rejected: " + reason)

    Health.getInstance().getStore().write(weight).onResult(on_written)
    # end::health-java-005[]
