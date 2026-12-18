# Python twin of kanban-veto.
from java.com.codename1.io import Log
from java.com.codename1.kanban import DefaultKanbanModel
from java.com.codename1.ui.kanban import KanbanAdapter, KanbanBoard


def snippet():
    # tag::kanban-veto[]
    board = KanbanBoard(DefaultKanbanModel())

    class _Listener(KanbanAdapter):
        def cardMoving(self, b, card, column, lane, index):
            # only reviewed work may be finished
            return column.getId() != "done" or card.getTags().contains("reviewed")

        def cardMoved(self, b, card):
            Log.p(str(card.getTitle()) + " is now in " + str(card.getColumnId()))

        def cardOpened(self, b, card):
            Log.p("Show the details of " + str(card.getId()))

    board.addKanbanListener(_Listener())
    # end::kanban-veto[]
    return board
