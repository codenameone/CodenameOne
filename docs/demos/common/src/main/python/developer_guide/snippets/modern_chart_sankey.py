# Python twin of modern-chart-sankey.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import SankeySeries


def snippet():
    # tag::modern-chart-sankey[]
    chart = Chart().setTitle("Energy flow")
    flow = SankeySeries("Energy")
    (flow.addLink("Solar", "Grid", 40).addLink("Wind", "Grid", 30).addLink("Gas", "Grid", 60)
        .addLink("Gas", "Industry", 20).addLink("Grid", "Homes", 55)
        .addLink("Grid", "Industry", 45).addLink("Grid", "Losses", 30))
    chart.addSeries(flow)
    # end::modern-chart-sankey[]
