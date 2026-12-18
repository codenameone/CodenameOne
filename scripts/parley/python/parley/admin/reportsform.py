"""What people reported, and what was done about it."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.parley.api import ReasonDto

from parley import telemetry
from parley.admin import panes as panesmod
from parley.net import api
from parley.ui import lang, ui

_FILTERS = ["OPEN", "RESOLVED"]
_FILTER_NAMES = ["Open", "Resolved"]


class ReportsForm:
    def __init__(self, panes):
        self.panes = panes
        self.items = ui.itemList("reports")
        self.filter = "OPEN"
        top = Container(BoxLayout.y())
        top.setUIID("PlPage")

        def chosen(value):
            self.filter = value
            self.load()

        top.add(ui.choice("filter", _FILTER_NAMES, _FILTERS, self.filter, chosen))
        panes.list("Reports", "Reports", panesmod.listed(top, self.items), self.load)

    def load(self):
        asked = self.filter

        def found(reports):
            if asked == self.filter:
                self.fill(reports)

        api.admin().reports(asked, Net.to(found, ui.failed(self.items, self.load)))

    def fill(self, reports):
        self.items.removeAll()
        if reports is not None:
            for report in reports:
                row = ui.row(FontImage.MATERIAL_REPORT, report.subject(),
                             report.reason() + ui.DOT + ui.when(report.createdAt()), None)
                self.items.add(ui.tap(row, "report-" + str(report.id()), lambda e, r=report: self.open(r)))
        if self.items.getComponentCount() == 0:
            self.items.add(ui.empty(FontImage.MATERIAL_TASK_ALT,
                                    "Nothing to review" if self.filter == "OPEN" else "Nothing resolved yet", None))
        self.panes.refresh()

    def open(self, report):
        from parley.admin import usersform
        page = ui.page()
        page.add(ui.fact("About", report.subject()))
        page.add(ui.fact("From", report.reporter()))
        page.add(ui.fact("When", ui.when(report.createdAt())))
        page.add(ui.fact("Status", "Open" if report.status() == "OPEN" else "Resolved"))
        ui.section(page, "Reason")
        page.add(ui.text(report.reason(), "PlRowDetail"))
        if report.evidence() is not None and len(report.evidence()) > 0:
            ui.section(page, "What the reporter attached")
            evidence = ui.text(report.evidence(), "PlNotice")
            evidence.setName("evidence")
            page.add(evidence)
        page.add(ui.secondary("Open the account", "openSubject",
                              lambda e: usersform.showIn(self.panes, report.subject())))
        if report.status() == "OPEN":
            def resolved(done):
                telemetry.reportResolved("resolved")
                # Past the reason and the report alike: the list again.
                self.panes.home()
                self.load()

            def why(text):
                api.admin().resolve(report.id(), ReasonDto(text), Net.to(resolved, ui.fail))

            page.add(ui.primary("Resolve", "resolve",
                                lambda e: self.panes.reason("Resolve report", lang.tr("What was done about it?"),
                                                            "Resolve", why)))
        self.panes.detail(report.subject(), "Report", page)


def show(previous):
    ReportsForm(panesmod.phone(previous))
