# Python twin of chart-transition.
from java.com.codename1.charts.transitions import SeriesTransition, XYSeriesTransition


def snippet(chart, readings):
    # tag::chart-transition[]
    transition = XYSeriesTransition(chart, readings)
    transition.setEasing(SeriesTransition.EASING_IN_OUT)
    transition.setDuration(600)

    # The buffer starts out empty. Write the NEW shape of the series into
    # it -- every point, not only the ones that changed -- because the
    # buffer is what the series is tweened towards.
    next = transition.getBuffer()
    next.add(0, 12)
    next.add(1, 19)
    next.add(2, 7)

    transition.animateChart()
    # end::chart-transition[]
