# Python twin of chart-treemap.
from java.com.codename1.ui.chart import Chart, TreeNode
from java.com.codename1.ui.chart.series import TreemapSeries


def snippet():
    # tag::chart-treemap[]
    root = TreeNode("Portfolio")
    tech = root.add(TreeNode("Tech"))
    tech.add(TreeNode("ACME", 120))
    tech.add(TreeNode("Globex", 80))
    tech.add(TreeNode("Initech", 35))
    energy = root.add(TreeNode("Energy"))
    energy.add(TreeNode("Solar", 60))
    energy.add(TreeNode("Wind", 40))
    root.add(TreeNode("Cash", 30))
    chart = Chart().setTitle("Portfolio")
    chart.addSeries(TreemapSeries("Holdings", root))
    # end::chart-treemap[]
