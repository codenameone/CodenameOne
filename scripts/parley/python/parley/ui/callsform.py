"""The history of calls."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout

from parley.chat import calls, messenger
from parley.net import api
from parley.store import store
from parley.ui import ui


def show(previous):
    form = ui.form("Calls", "Calls")
    ui.back(form, previous)
    items = ui.itemList("calls")
    form.add(BorderLayout.CENTER, items)

    def load():
        api.calls().history(Net.to(lambda history: _fill(items, history), ui.failed(items, load)))

    form.addShowListener(lambda e: load())
    form.show()


def _fill(items, history):
    items.removeAll()
    me = messenger.me()
    for call in history or []:
        outgoing = me == call.caller()
        missed = call.state() == "MISSED" or call.state() == "DECLINED"
        other = call.callee() if outgoing else call.caller()
        title = store.title(call.conversationId()) if store.conversation(call.conversationId()) is not None else other
        length = (call.endedAt() - call.answeredAt()) // 1000 if call.answeredAt() > 0 \
            and call.endedAt() > call.answeredAt() else 0
        detail = "Outgoing" if outgoing else ("Missed" if missed else "Incoming")
        if length > 0:
            detail += ui.DOT + str(length // 60) + ":" + ("0" if length % 60 < 10 else "") + str(length % 60)
        detail += ui.DOT + ui.listTime(call.startedAt())
        kind = Label("", "PlTickFailed" if missed and not outgoing else "PlTick")
        FontImage.setMaterialIcon(kind, FontImage.MATERIAL_VIDEOCAM if call.video() else FontImage.MATERIAL_CALL, 3.4)
        if outgoing:
            glyph = FontImage.MATERIAL_CALL_MADE
        elif missed:
            glyph = FontImage.MATERIAL_CALL_MISSED
        else:
            glyph = FontImage.MATERIAL_CALL_RECEIVED
        row = ui.row(glyph, title, detail, kind)
        items.add(ui.tap(row, "call-" + call.id(),
                         lambda e, c=call: calls.start(c.conversationId(), c.video())))
    if items.getComponentCount() == 0:
        items.add(ui.empty(FontImage.MATERIAL_CALL, "No calls yet", "Calls are end-to-end encrypted, like messages."))
    items.revalidate()
