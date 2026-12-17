# Python twin of chart-dense-labels.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries


def snippet():
    # tag::chart-dense-labels[]
    cities = ["Amsterdam", "Barcelona", "Copenhagen", "Dusseldorf", "Edinburgh", "Frankfurt",
        "Gothenburg", "Helsinki", "Istanbul", "Johannesburg", "Krakow", "Lisbon"]
    values = [42, 55, 48, 63, 71, 66, 80, 77, 69, 85, 92, 88]
    chart = Chart().setTitle("Visitors").setXAxis(CategoryAxis(Axis.BOTTOM, cities))
    chart.addSeries(BarSeries("Thousands").setData(None, values).setShowValues(True))
    # end::chart-dense-labels[]
