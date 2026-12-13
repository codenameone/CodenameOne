# Python twin of graph-live (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph.arrange import ForceArrangement
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-live[]
    graph = NodeGraph()
    graph.setLiveArrangement(ForceArrangement())
    # end::graph-live[]
