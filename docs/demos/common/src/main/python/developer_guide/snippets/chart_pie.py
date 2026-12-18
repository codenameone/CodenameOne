# Python twin of chart-pie.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import PieSeries


def snippet():
    # tag::chart-pie[]
    chart = Chart().setTitle("Mobile OS share")
    chart.addSeries(PieSeries("Share").setData(
        ["Android", "iOS", "Samsung", "KaiOS", "Other"],
        [70.1, 28.5, 0.6, 0.3, 0.5]))
    # end::chart-pie[]
