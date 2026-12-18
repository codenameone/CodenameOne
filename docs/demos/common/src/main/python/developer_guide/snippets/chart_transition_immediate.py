# Python twin of chart-transition-immediate.
from java.com.codename1.charts.transitions import XYSeriesTransition


def snippet(chart, readings):
    # tag::chart-transition-immediate[]
    transition = XYSeriesTransition(chart, readings)
    transition.getBuffer().add(3, 22)
    transition.updateChart()
    # end::chart-transition-immediate[]
