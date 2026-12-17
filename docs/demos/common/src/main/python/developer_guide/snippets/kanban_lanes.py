# Python twin of kanban-lanes (Kanban-Board.asciidoc).
from java.com.codename1.kanban import DefaultKanbanModel, KanbanCard, KanbanColumn, KanbanLane
from java.com.codename1.ui.kanban import KanbanBoard


def snippet():
    # tag::kanban-lanes[]
    model = DefaultKanbanModel()
    model.addColumn(KanbanColumn("todo", "To do"))
    model.addColumn(KanbanColumn("doing", "Doing").setWipLimit(2))
    model.addColumn(KanbanColumn("done", "Done").setCollapsed(True))
    model.setEnforceWipLimits(True)

    model.addLane(KanbanLane("app", "App"))
    model.addLane(KanbanLane("server", "Server"))

    model.addCard("todo", KanbanCard("c1", "Dark mode").setLaneId("app"))
    model.addCard("doing", KanbanCard("c2", "Offline drafts").setLaneId("app"))
    model.addCard("todo", KanbanCard("c3", "Rate limit the login").setLaneId("server"))
    model.addCard("doing", KanbanCard("c4", "Move reports to a queue").setLaneId("server"))

    board = KanbanBoard(model)
    # end::kanban-lanes[]
