# Python twin of kanban-first (Kanban-Board.asciidoc).
from java.com.codename1.kanban import DefaultKanbanModel, KanbanCard, KanbanColumn
from java.com.codename1.ui import Form
from java.com.codename1.ui.kanban import KanbanBoard
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::kanban-first[]
    model = DefaultKanbanModel()
    model.addColumn(KanbanColumn("todo", "To do"))
    model.addColumn(KanbanColumn("doing", "Doing"))
    model.addColumn(KanbanColumn("done", "Done"))

    model.addCard("todo", KanbanCard("c1", "Dark mode for the settings screen")
            .addTag("ui").setBadge("3d"))
    model.addCard("todo", KanbanCard("c2", "Crash on rotate")
            .setDescription("Only on tablets, only in the gallery").addTag("bug"))
    model.addCard("doing", KanbanCard("c3", "Offline drafts").addTag("sync"))
    model.addCard("done", KanbanCard("c4", "Upgrade the database"))

    board = KanbanBoard(model)

    form = Form("Sprint", BorderLayout())
    form.add(BorderLayout.CENTER, board)
    form.show()
    # end::kanban-first[]
