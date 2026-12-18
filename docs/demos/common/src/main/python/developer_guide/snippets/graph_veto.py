# Python twin of graph-veto.
from java.com.codename1.graph import GraphEdge, GraphNode, GraphPort
from java.com.codename1.io import Log
from java.com.codename1.ui.graph import GraphAdapter, NodeGraph


# tag::graph-veto[]
class _Veto(GraphAdapter):
    def edgeCreating(self, g, source, sourcePort, target, targetPort):
        return "material" != str(source.getId())

    def edgeCreated(self, g, edge):
        Log.p("Connected " + str(edge.getSourceId()) + " to " + str(edge.getTargetId()))


def make_editor():
    editor = NodeGraph()
    editor.addGraphListener(_Veto())
    return editor
# end::graph-veto[]
