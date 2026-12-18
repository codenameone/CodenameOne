# Python twin of chart-funnel.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import FunnelSeries


def snippet():
    # tag::chart-funnel[]
    chart = Chart().setTitle("Signup funnel")
    chart.addSeries(FunnelSeries("Funnel").setData(
        ["Visited", "Viewed pricing", "Started trial", "Paid"],
        [12000, 4200, 900, 210]))
    # end::chart-funnel[]
