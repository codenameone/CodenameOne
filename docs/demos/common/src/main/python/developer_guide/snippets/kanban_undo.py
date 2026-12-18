# Python twin of kanban-undo (Kanban-Board.asciidoc).
from java.com.codename1.io import Log, Preferences
from java.com.codename1.kanban import DefaultKanbanModel, KanbanJson
from java.com.codename1.ui.kanban import KanbanBoard
from java.com.codename1.util import UndoHistory


def snippet():
    # tag::kanban-undo[]
    board = KanbanBoard(DefaultKanbanModel())
    # later, from a button or a menu: the last change in the application
    UndoHistory.getGlobal().undo()

    Preferences.set("board", KanbanJson.toJson(board.getModel()))
    saved = Preferences.get("board", None)
    if saved is not None:
        try:
            board.setModel(KanbanJson.fromJson(saved))
        except OSError as notABoard:
            Log.e(notABoard)
    # end::kanban-undo[]
