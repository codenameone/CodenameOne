# Python twin of graph-components (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Slider
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-components[]
    graph = NodeGraph()

    def createComponent(g, node):
        if not "material".equals(node.getId()):
            return None
        return Slider()
    graph.setNodeComponentFactory(createComponent)
    # end::graph-components[]
