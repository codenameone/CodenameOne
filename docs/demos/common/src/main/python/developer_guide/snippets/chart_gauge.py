# Python twin of chart-gauge.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import GaugeSeries


def snippet():
    # tag::chart-gauge[]
    chart = Chart().setTitle("CPU load")
    chart.addSeries(GaugeSeries("CPU", 0, 100).setValue(72).setUnit("%")
        .addBand(0, 60, 0x009E73).addBand(60, 85, 0xE69F00).addBand(85, 100, 0xD55E00))
    # end::chart-gauge[]
