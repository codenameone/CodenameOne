# Python twin of health-java-008.
from java.com.codename1.health import Health, HealthUnit, QuantitySample
from java.com.codename1.health.sensors import (HealthSensorProfile, SensorDiscoveryListener,
        SensorSampleListener, SensorScanSettings, SensorSessionOptions)
from java.com.codename1.io import Log


def snippet():
    # tag::health-java-008[]
    sensors = Health.getInstance().getSensors()
    if not sensors.isSupported():
        return None
    settings = (SensorScanSettings()
            .addProfile(HealthSensorProfile.HEART_RATE)
            .setTimeoutMillis(15000))

    class _Samples(SensorSampleListener):
        def sensorSample(self, s, sample):
            if isinstance(sample, QuantitySample):
                Log.p("bpm: " + str(sample.getValue(HealthUnit.COUNT_PER_MINUTE)))

        def sensorStateChanged(self, s, state):
            pass

        def sensorError(self, s, e):
            pass

    class _Discovery(SensorDiscoveryListener):
        def sensorDiscovered(self, sensor):
            def on_connected(session, err):
                if err is not None:
                    return
                session.addListener(_Samples())

            sensors.connect(sensor, HealthSensorProfile.HEART_RATE,
                    SensorSessionOptions().setAutoReconnect(True)).onResult(on_connected)

        def scanFailed(self, e):
            Log.e(e)

    sensors.startScan(settings, _Discovery())
    # end::health-java-008[]
    return None
