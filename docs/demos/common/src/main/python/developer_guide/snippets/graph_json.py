# Python twin of graph-json (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import GraphJson
from java.com.codename1.io import Log, Preferences
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-json[]
    graph = NodeGraph()
    Preferences.set("diagram", GraphJson.toJson(graph.getModel()))

    saved = Preferences.get("diagram", None)
    if saved is not None:
        try:
            graph.setModel(GraphJson.fromJson(saved))
        except OSError as notAGraph:
            Log.e(notAGraph)
    # end::graph-json[]
