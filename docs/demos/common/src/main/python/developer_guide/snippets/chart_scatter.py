# Python twin of chart-scatter.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import ScatterSeries


def snippet():
    # tag::chart-scatter[]
    chart = Chart().setTitle("Height and weight")
    chart.getXAxis().setTitle("cm")
    chart.getYAxis().setTitle("kg")
    chart.addSeries(ScatterSeries("People").setData(
        [158, 162, 165, 170, 172, 175, 178, 181, 185, 190],
        [52, 58, 61, 66, 70, 69, 77, 80, 84, 90], None))
    # end::chart-scatter[]
