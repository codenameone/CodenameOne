# Python twin of graph-groups (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import DefaultGraphModel, GraphGroup, GraphNode


def snippet():
    # tag::graph-groups[]
    model = DefaultGraphModel()
    model.addNode(GraphNode("orders", "Orders"))
    model.addNode(GraphNode("billing", "Billing"))
    model.addNode(GraphNode("db", "Database"))

    model.addGroup(GraphGroup("backend", "Backend"))
    model.getNode("orders").setGroupId("backend")
    model.getNode("billing").setGroupId("backend")

    write = model.addEdge("orders", "db")
    write.setLabel("writes")
    model.getNode("db").setStyleKey("storage")
    # end::graph-groups[]
