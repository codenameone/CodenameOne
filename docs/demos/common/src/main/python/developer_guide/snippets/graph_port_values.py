# Python twin of graph-port-values (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Double, String
from java.com.codename1.ui import TextField
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-port-values[]
    graph = NodeGraph()

    def createEditor(g, node, port):
        if not "number".equals(port.getType()):
            return None
        field = TextField(String.valueOf(port.getValue()), "", 4, TextField.DECIMAL)
        field.addActionListener(lambda e: g.setPortValue(port, Double.valueOf(field.getAsDouble(0))))
        return field
    graph.setPortEditorFactory(createEditor)
    # end::graph-port-values[]
