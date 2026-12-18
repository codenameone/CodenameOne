# Python twin of chart-doughnut.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import PieSeries


def snippet():
    # tag::chart-doughnut[]
    chart = Chart().setTitle("Monthly budget")
    chart.addSeries(PieSeries("Budget").setInnerRadius(0.6).setCenterText("3,000")
        .setLabelMode(PieSeries.LABELS_INSIDE)
        .setData(["Rent", "Food", "Transport", "Fun", "Savings"],
                [1200, 600, 250, 300, 650]))
    # end::chart-doughnut[]
