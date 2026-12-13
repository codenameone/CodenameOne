"""The intake board: the jobs that are not on anyone's route yet, by why not.

It is a status view beside the Gantt board, never a second way to plan. A
card dropped in another column asks the server to move the job between the
intake states -- ready to schedule, awaiting parts, blocked -- and the server
decides: the role, the transition and the job's state are all checked there.
Until it answers the card sits where it was dropped; a refusal, an error or no
connection puts it back and says why. Nothing is scheduled from here: the
Scheduled column takes no drops, and "Schedule on board" opens the Gantt,
where every placement is checked against skills, hours and travel.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.kanban import DefaultKanbanModel, KanbanCard, KanbanColumn
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.kanban import KanbanAdapter, KanbanBoard
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.fieldline.api import IntakeDto

from fieldline.net import api
from fieldline.ui import lang, layouts, ui

READY = "UNASSIGNED"
PARTS = "AWAITING_PARTS"
BLOCKED = "BLOCKED"
SCHEDULED = "SCHEDULED"

_KINDS = ["REPAIR", "INSPECTION", "MAINTENANCE", "INSTALL"]
_KIND_NAMES = ["Repair", "Inspection", "Maintenance", "Install"]


class _Listener(KanbanAdapter):
    def __init__(self, intake):
        super().__init__()
        self._intake = intake
        self._fromColumn = None
        self._fromIndex = 0

    def cardMoving(self, b, card, to, lane, index):
        intake = self._intake
        if card.getId() in intake._pending:
            return False
        if to.getId() == SCHEDULED and card.getColumnId() != SCHEDULED:
            ui.say("Jobs are scheduled on the board, not here")
            return False
        self._fromColumn = card.getColumnId()
        self._fromIndex = intake._model.getCards(intake._column(self._fromColumn), None).indexOf(card)
        return True

    def cardMoved(self, b, card):
        intake = self._intake
        source = self._fromColumn
        at = self._fromIndex
        to = card.getColumnId()
        if to is None or to == source:
            return
        intake._pending.add(card.getId())

        def moved(job):
            intake._pending.discard(card.getId())
            card.setUserData(job)
            card.setBadge(None)
            if job is not None and to != job.status():
                intake._snapBack(card, job.status(), at)

        def failed(status, message):
            intake._pending.discard(card.getId())
            intake._snapBack(card, source, at)
            ui.fail(status, message)

        api.dispatch().intake(card.getId(), IntakeDto(to), Net.to(moved, failed))

    def cardOpened(self, b, card):
        self._intake._openGantt()

    def cardAdding(self, b, card, column, lane):
        return False

    def cardRenaming(self, b, card, title):
        return False

    def cardRemoving(self, b, card):
        return False

    def columnMoving(self, b, column, index):
        return False


class IntakeBoard:
    def __init__(self, f, openGantt):
        self._form = f
        self._openGantt = openGantt
        self.root = Container(BorderLayout())
        self._model = DefaultKanbanModel()
        self._board = KanbanBoard(self._model)
        # Cards whose move the server has not answered yet; they hold still.
        self._pending = set()
        self.root.setName("intake")
        self._model.addColumn(KanbanColumn(READY, lang.tr("Ready to schedule")))
        self._model.addColumn(KanbanColumn(PARTS, lang.tr("Awaiting parts")))
        self._model.addColumn(KanbanColumn(BLOCKED, lang.tr("Blocked")))
        self._model.addColumn(KanbanColumn(SCHEDULED, lang.tr("Scheduled")))
        self._board.setName("intakeBoard")
        # Drags only. Cards are jobs, made and named elsewhere, and an undo
        # would move a card without asking the server.
        self._board.setInlineAdd(False)
        self._board.setInlineEditing(False)
        self._board.setColumnReorderEnabled(False)
        self._board.setUndoHistory(None)
        # A phone shows one column at a time and comes to rest on one.
        self._board.setColumnWidth(48)
        self._board.setColumnSnap(not layouts.wide())
        self._board.addKanbanListener(_Listener(self))
        self.root.add(BorderLayout.CENTER, self._board)
        self.root.add(BorderLayout.SOUTH, ui.primary("Schedule on board", "scheduleOnBoard",
                                                     lambda e: self._openGantt()))

    def load(self):
        def failed(status, message):
            ui.fail(status, message)
            if self._model.getCardCount(self._model.getColumns().get(0)) == 0:
                self.root.removeComponent(self._board)
                self.root.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_CLOUD_OFF, message,
                                                            "Intake needs the server; nothing was changed."))
                self._form.revalidate()

        api.dispatch().board(0, 5, Net.to(lambda b: self._fill(b.jobs()), failed))

    def _fill(self, jobs):
        for c in self._model.getColumns():
            for card in list(self._model.getCards(c, None)):
                self._model.removeCard(card)
        for j in jobs:
            status = j.status()
            if status not in (READY, PARTS, BLOCKED, SCHEDULED):
                continue
            card = KanbanCard(j.id(), j.title())
            card.setDescription(j.siteName())
            card.addTag(lang.tr(_kindName(j.kind())))
            if status == SCHEDULED and j.techName():
                card.setBadge(j.techName())
            card.setUserData(j)
            self._model.addCard(status, card)
        self._board.modelChanged()
        self._form.revalidate()

    def _column(self, columnId):
        for c in self._model.getColumns():
            if c.getId() == columnId:
                return c
        return None

    def _snapBack(self, card, columnId, index):
        # Puts a card back where the server says the job is, without asking
        # anyone: the listeners are for the user's drags.
        c = self._column(columnId)
        if c is not None:
            self._model.moveCard(card, c, None, min(index, self._model.getCardCount(c)))
        self._board.modelChanged()
        self._board.repaint()


def show(previous):
    """The board as a screen of its own, on a phone."""
    f = ui.form("Intake", "Intake")
    ui.back(f, lambda: previous.showBack())
    intake = IntakeBoard(f, lambda: previous.showBack())
    f.add(BorderLayout.CENTER, intake.root)
    f.show()
    intake.load()


def content(f, openGantt):
    """The board as a page of the console; ``openGantt`` goes to the board."""
    intake = IntakeBoard(f, openGantt)
    intake.load()
    return intake.root


def _kindName(k):
    for code, name in zip(_KINDS, _KIND_NAMES):
        if code == k:
            return name
    return "" if k is None else k
