# Python twin of health-java-004 (Health.asciidoc).
from java.com.codename1.health import AggregateMetric, AggregateQuery, Health, HealthDataType, HealthInterval, HealthTimeRange, HealthUnit
from java.com.codename1.io import Log
from java.java.time import ZoneId


def snippet():
    # tag::health-java-004[]
    query = (AggregateQuery()
            .addType(HealthDataType.STEPS)
            .addMetric(AggregateMetric.TOTAL)
            .setTimeRange(HealthTimeRange.calendarDays(7, ZoneId.systemDefault()))
            # Calendar days, not a fixed 24 hours: a day is 23 or 25 hours
            # across a daylight-saving transition.
            .setBucket(HealthInterval.calendarDays(1, ZoneId.systemDefault())))

    def on_buckets(buckets, err):
        if err is not None:
            Log.e(err)
            return
        for bucket in buckets:
            total = bucket.get(HealthDataType.STEPS, AggregateMetric.TOTAL)
            if total is None:
                # No data for that day. NOT the same as zero steps --
                # render a gap rather than a bar at zero.
                continue
            Log.p(str(bucket.getBucketStartMillis()) + ": "
                    + str(int(total.getValue(HealthUnit.COUNT))))

    Health.getInstance().getStore().aggregate(query).onResult(on_buckets)
    # end::health-java-004[]
