# Python twin of chart-sunburst.
from java.com.codename1.ui.chart import Chart, TreeNode
from java.com.codename1.ui.chart.series import SunburstSeries


def snippet():
    # tag::chart-sunburst[]
    root = TreeNode("Disk")
    media = root.add(TreeNode("Media"))
    media.add(TreeNode("Photos", 48))
    media.add(TreeNode("Videos", 72))
    media.add(TreeNode("Music", 20))
    apps = root.add(TreeNode("Apps"))
    apps.add(TreeNode("Games", 35))
    apps.add(TreeNode("Tools", 12))
    root.add(TreeNode("System", 25))
    chart = Chart().setTitle("Storage (GB)")
    chart.addSeries(SunburstSeries("Storage", root))
    # end::chart-sunburst[]
