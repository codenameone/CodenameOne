"""Time off waiting for an answer. Approving one is what substitution is: the
planner takes the technician off those days and re-places their jobs on the
rest of the crew, and the card that comes back says who got what."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.fieldline.api import DecisionDto

from fieldline import telemetry
from fieldline.dispatch import runview
from fieldline.field import timeoffform
from fieldline.net import api
from fieldline.ui import layouts, ui


def show(previous, changed):
    f = ui.form("Time-off requests", "TimeOffQueue")

    def leave():
        changed()
        previous.showBack()

    ui.back(f, leave)
    p = ui.page()
    f.add(BorderLayout.CENTER, p)
    f.show()
    _load(f, p)


def content(f):
    """The queue as a page of the console, on ``f``, filled in as it is
    made."""
    p = ui.page()
    p.setName("TimeOffQueue")
    _load(f, p)
    return p


def _load(f, p, header=None):
    # Fills the queue, with ``header`` -- what the last decision changed --
    # above it.
    api.dispatch().timeOff(Net.to(lambda lst: _fill(f, p, lst, header), ui.fail))


def _fill(f, p, lst, header):
    p.removeAll()
    if header is not None:
        p.add(header)
    if lst.isEmpty():
        p.add(ui.empty(FontImage.MATERIAL_INBOX, "Nothing waiting", "New requests from the crew land here."))
    for t in lst:
        card = Container(BoxLayout.y())
        card.setUIID("FlCard")
        card.add(ui.person(t.techName(), timeoffform.range_(t.start(), t.end()),
                           ui.badge(timeoffform.reasonName(t.reason()), "FlBadgeKind")))
        buttons = Container(GridLayout(1, 2))
        buttons.add(ui.secondary("Decline", "decline-" + t.id(), lambda e, t=t: _decide(f, p, t, False)))
        buttons.add(ui.primary("Approve and cover", "approve-" + t.id(), lambda e, t=t: _decide(f, p, t, True)))
        card.add(buttons)
        p.add(card)
    layouts.dress(p)
    f.revalidate()


def _decide(f, p, t, approve):
    def decided(run):
        if approve:
            telemetry.absenceCovered()
        _load(f, p, runview.card(f, run) if run is not None and approve else None)

    api.dispatch().decide(t.id(), DecisionDto(approve), Net.to(decided, ui.fail))
