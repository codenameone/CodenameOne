# Python twin of chart-histogram.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import HistogramSeries


def snippet():
    # tag::chart-histogram[]
    samples = [0.0] * 200
    for i in range(len(samples)):
        # a made up, roughly bell shaped spread of response times
        samples[i] = 40 + (i * 37) % 23 + (i * 11) % 17 + (i * 7) % 13
    chart = Chart().setTitle("Response times")
    chart.addSeries(HistogramSeries("Requests").setSamples(samples, 12))
    # end::chart-histogram[]
