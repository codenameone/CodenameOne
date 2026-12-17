# Python twin of clockTimeline.
from datetime import datetime
from java.com.codename1.surfaces import Surfaces, WidgetTimeline
from java.java.util import Date


def snippet(build_clock_face):
    # tag::clockTimeline[]
    timeline = (WidgetTimeline()
                .setContent(build_clock_face())
                .setReloadPolicy(WidgetTimeline.RELOAD_AT_END))
    now = datetime.now().replace(second=0, microsecond=0)
    minute_start = int(now.timestamp() * 1000)
    base_minutes = now.hour * 60 + now.minute
    for m in range(60):
        total_minutes = base_minutes + m
        # clock convention: degrees, 0 = 12 o'clock, clockwise positive
        state = {
            "minuteAngle": float(total_minutes % 60 * 6),
            "hourAngle": float(total_minutes % 720 * 0.5),
        }
        timeline.addEntry(Date(minute_start + m * 60000), state)
    Surfaces.publish("analog_clock", timeline)
    # end::clockTimeline[]
