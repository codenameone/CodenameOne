"""Every change a run of the planner made, with its reason."""
from java.com.codename1.ui.layouts import BorderLayout

from fieldline.dispatch import runview
from fieldline.ui import ui


def show(previous, run):
    f = ui.form(runview.kind(run.kind()), "Run")
    ui.back(f, previous)
    f.add(BorderLayout.CENTER, page(run))
    f.show()


def page(run):
    """What a run changed, as a page: the screen's content on a phone, the
    detail beside the list of runs in the console."""
    p = ui.page()
    p.add(ui.text(run.summary(), "FlRunSummary"))
    if run.before() is not None and run.after() is not None:
        p.add(runview.deltas(run.before(), run.after()))
    ui.section(p, "Changes")
    lst = ui.list_("changes")
    # A list fills a screen of its own; here it is part of the page, which
    # scrolls, and it is filled at once rather than fetched.
    lst.removeAll()
    lst.setScrollableY(False)
    if run.changes() is not None:
        for c in run.changes():
            lst.add(runview.change(c))
    p.add(lst)
    p.add(ui.label(ui.when(run.at()), "FlRunFoot"))
    return p
