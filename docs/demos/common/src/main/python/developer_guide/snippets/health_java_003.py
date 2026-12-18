# Python twin of health-java-003 (Health.asciidoc).
from java.com.codename1.health import Health, HealthDataType, HealthTimeRange, HealthUnit, SampleQuery
from java.com.codename1.io import Log


def snippet():
    # tag::health-java-003[]
    query = (SampleQuery()
            .addType(HealthDataType.HEART_RATE)
            .setTimeRange(HealthTimeRange.lastHours(24))
            .setSortDescending(True)
            .setLimit(500))

    def on_samples(samples, err):
        if err is not None:
            Log.e(err)
            return
        for s in samples:
            hr = s
            # Reading a value forces you to name the unit, which is
            # what removes the whole wrong-unit class of bug.
            bpm = hr.getValue(HealthUnit.COUNT_PER_MINUTE)
            Log.p(str(hr.getStartMillis()) + ": " + str(bpm) + " bpm")

    Health.getInstance().getStore().readSamples(query).onResult(on_samples)
    # end::health-java-003[]
