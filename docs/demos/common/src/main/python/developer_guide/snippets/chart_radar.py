# Python twin of chart-radar.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import RadarSeries


def snippet():
    # tag::chart-radar[]
    chart = Chart().setTitle("Players")
    chart.addSeries(RadarSeries("Alice", "Speed", "Power", "Range", "Defense", "Stamina", "Agility")
        .setValues(8, 6, 7, 5, 9, 7))
    chart.addSeries(RadarSeries("Bob").setValues(5, 9, 4, 8, 6, 3))
    # end::chart-radar[]
