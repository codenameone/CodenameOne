"""What a run of the planner did, as a card: the figures that matter before
and after, each with its change coloured by whether it got better, and the jobs
that moved with the reason for each."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout

from fieldline.ui import lang, ui


def card(source, run):
    from fieldline.dispatch import runform
    c = Container(BoxLayout.y())
    c.setUIID("FlRunCard")
    c.setName("runCard")
    head = Container(BorderLayout())
    icon = Label("", "FlRunIcon")
    ui.icon(icon, FontImage.MATERIAL_AUTO_FIX_HIGH, 4.0)
    head.add(BorderLayout.WEST, icon)
    words = Container(BoxLayout.y())
    words.add(ui.label(kind(run.kind()), "FlRunTitle"))
    words.add(ui.text(run.summary(), "FlRunSummary"))
    head.add(BorderLayout.CENTER, words)
    c.add(head)
    if run.before() is not None and run.after() is not None:
        c.add(deltas(run.before(), run.after()))
    moved = 0 if run.changes() is None else run.changes().size()
    if run.changes() is not None:
        shown = 0
        for ch in run.changes():
            if shown >= 4:
                break
            shown += 1
            c.add(change(ch))
    if moved > 4:
        c.add(ui.link(lang.tr("All {0} changes", str(moved)), "allChanges", lambda e: runform.show(source, run)))
    # Wraps: the operator counts run long and were cut off at the card's edge
    # in a side panel.
    c.add(ui.text(lang.tr("{0} iterations in {1} ms", str(run.iterations()), str(run.millis())) + ui.DOT
                  + run.operators(), "FlRunFoot"))
    return c


def deltas(b, a):
    cells = [_delta("Unassigned", b.unassigned(), a.unassigned(), False, "")]
    # A figure that is nought before and after says nothing; leaving it out
    # keeps the rest readable in a narrow inspector.
    if b.lateJobs() != 0 or a.lateJobs() != 0:
        cells.append(_delta("Past SLA", b.lateJobs(), a.lateJobs(), False, ""))
    cells.append(_delta("Driving", b.driveMinutes(), a.driveMinutes(), False, " min"))
    if b.overtimeMinutes() != 0 or a.overtimeMinutes() != 0:
        cells.append(_delta("Overtime", b.overtimeMinutes(), a.overtimeMinutes(), False, " min"))
    cells.append(_delta("Booked", b.utilizationPct(), a.utilizationPct(), True, "%"))
    grid = Container(GridLayout(1, len(cells)))
    grid.setUIID("FlDeltas")
    for cell in cells:
        grid.add(cell)
    return grid


def _delta(caption, before, after, upIsGood, unit):
    box = Container(BoxLayout.y())
    box.setUIID("FlDelta")
    box.add(ui.label(_amount(after, unit), "FlDeltaValue"))
    d = after - before
    style = "FlDeltaSame" if d == 0 else "FlDeltaGood" if (d > 0) == upIsGood else "FlDeltaBad"
    words = "=" if d == 0 else ("+" if d > 0 else "-") + _amount(abs(d), unit)
    box.add(ui.label(words, style))
    box.add(ui.label(caption, "FlDeltaCaption"))
    return box


def _amount(value, unit):
    # A week of driving is thousands of minutes, which does not fit a quarter
    # of the inspector: past two hours the figure is whole hours.
    if unit == " min" and value >= 120:
        return str((value + 30) // 60) + " h"
    return str(value) + unit


def change(c):
    source = c.fromTech() if c.fromTech() else lang.tr("unassigned")
    to = c.toTech() if c.toTech() else lang.tr("unassigned")
    if source == to:
        detail = lang.tr("{0}, moved to {1}", to, ui.clock(c.toStart()))
    else:
        detail = source + "  →  " + to + (ui.DOT + ui.clock(c.toStart()) if c.toStart() > 0 else "")
    if c.reason():
        detail = detail + "\n" + c.reason()
    return ui.row(FontImage.MATERIAL_SWAP_HORIZ, c.jobTitle(), detail, None)


def kind(k):
    if k == "ABSENCE":
        return lang.tr("Absence covered")
    if k == "TIME_OFF":
        return lang.tr("Time off covered")
    if k == "AVAILABILITY":
        return lang.tr("Re-planned for new hours")
    if k == "NEW_JOB":
        return lang.tr("New job placed")
    if k == "CREW":
        return lang.tr("Re-planned for a crew change")
    if k == "MOVE":
        return lang.tr("Manual move")
    return lang.tr("Schedule optimized")
