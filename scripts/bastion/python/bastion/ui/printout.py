"""A printed report: a statement, a receipt, a journal. It is laid out as
monospaced lines of a fixed width, paginated with the header repeated on
each page, drawn into page images and handed to the printer as a PDF."""
from java.com.codename1.components import ToastBar
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.printing import Printer, PrintResult
from java.com.codename1.ui import Button, Font, FontImage, Image
from java.java.util import Calendar, Date, TimeZone

from bastion.ui import lang, pdfpages

COLUMNS = 96
BANK = "Bastion"
PAGE_WIDTH_POINTS = 595
PAGE_HEIGHT_POINTS = 842
_ROW = 0
_TOTAL = 1
_NOTE = 2


class Section:
    def __init__(self, caption, headers, weights, numeric):
        self.caption_ = caption
        self.headers = list(headers)
        self.weights = list(weights)
        self.numeric = list(numeric)
        self.rows = []
        self.kinds = []

    def caption(self, text):
        self.caption_ = text
        return self

    def row(self, *cells):
        self.rows.append(list(cells))
        self.kinds.append(_ROW)
        return self

    def total(self, *cells):
        self.rows.append(list(cells))
        self.kinds.append(_TOTAL)
        return self

    def note(self, text):
        self.rows.append([text])
        self.kinds.append(_NOTE)
        return self

    def size(self):
        return len(self.rows)


class _Line:
    def __init__(self, text, bold, opens, heading):
        self.text = text
        self.bold = bold
        self.opens = opens
        self.heading = heading


class Page:
    def __init__(self):
        self.lines = []
        self.bold = []

    def add(self, text, strong):
        self.lines.append(text)
        self.bold.append(strong)


class Printout:
    def __init__(self, title, generated):
        self.title = title
        self.generated = generated
        self.generatedLabel = "Generated"
        self.pageLabel = "Page {0} of {1}"
        self.continuedLabel = "{0} (continued)"
        self.facts = []
        self.sections = []
        self.totals = []

    def fact(self, label, value):
        self.facts.append((label, "" if value is None else value))
        return self

    def section(self, caption, headers, weights, numeric):
        s = Section(caption, headers, weights, numeric)
        self.sections.append(s)
        return s

    def add(self, section):
        self.sections.append(section)
        return self

    def total(self, label, value):
        self.totals.append((label, "" if value is None else value))
        return self

    def lines(self):
        return [line.text for line in self._body()]

    def _body(self):
        out = [_Line(BANK, True, False, None), _Line(fit(self.title, COLUMNS), True, False, None),
               _Line("=" * COLUMNS, False, False, None)]
        labelWidth = len(self.generatedLabel)
        for f in self.facts:
            labelWidth = max(labelWidth, len(f[0]))
        labelWidth = min(labelWidth, COLUMNS // 3)
        for f in self.facts:
            out.append(_Line(fit(_pad(fit(f[0], labelWidth) + ":", labelWidth + 2) + f[1], COLUMNS),
                             False, False, None))
        out.append(_Line(_pad(self.generatedLabel + ":", labelWidth + 2) + stamp(self.generated),
                         False, False, None))
        for s in self.sections:
            w = widths(s.weights, COLUMNS)
            header = _cells(s.headers, w, s.numeric)
            rule = "-" * COLUMNS
            captioned = s.caption_ is not None and len(s.caption_) > 0
            if captioned:
                heading = [fit(self.continuedLabel.replace("{0}", s.caption_, 1), COLUMNS), header, rule]
            else:
                heading = [header, rule]
            out.append(_Line("", False, True, None))
            if captioned:
                out.append(_Line(fit(s.caption_, COLUMNS), False, True, None))
            out.append(_Line(header, False, True, None))
            out.append(_Line(rule, False, True, None))
            totalsBegun = False
            for at in range(len(s.rows)):
                kind = s.kinds[at]
                if kind == _NOTE:
                    out.append(_Line(fit(s.rows[at][0], COLUMNS), False, False, heading))
                    continue
                if kind == _TOTAL and not totalsBegun:
                    out.append(_Line(rule, False, False, heading))
                    totalsBegun = True
                out.append(_Line(_cells(s.rows[at], w, s.numeric), False, False, heading))
        if len(self.totals) > 0:
            out.append(_Line("", False, True, None))
            out.append(_Line("=" * COLUMNS, False, True, None))
            for at, t in enumerate(self.totals):
                room = max(1, COLUMNS - len(t[1]) - 1)
                last = at == len(self.totals) - 1
                out.append(_Line(_pad(fit(t[0], room), room + 1) + t[1], True, not last, None))
        return out

    def pages(self, linesPerPage):
        """The lines cut into pages: a block that opens a section stays
        with its first row, and a page that starts inside a table repeats
        its heading."""
        room = max(8, linesPerPage) - 2
        everything = self._body()
        pages = []
        page = Page()
        bodyLines = 0
        for at in range(len(everything)):
            line = everything[at]
            together = 1
            if line.opens:
                end = at
                while end < len(everything) and everything[end].opens:
                    end += 1
                together = min(end, len(everything) - 1) - at + 1
            if len(page.lines) + together > room and bodyLines > 0:
                pages.append(page)
                page = Page()
                bodyLines = 0
                page.add(fit(BANK + " - " + self.title, COLUMNS), True)
                page.add("=" * COLUMNS, False)
                if not line.opens and line.heading is not None:
                    for h in line.heading:
                        page.add(h, False)
            if bodyLines == 0 and len(pages) > 0 and len(line.text) == 0:
                continue
            page.add(line.text, line.bold)
            bodyLines += 1
        pages.append(page)
        for at, p in enumerate(pages):
            while len(p.lines) < room + 1:
                p.add("", False)
            number = fit(self.pageLabel.replace("{0}", str(at + 1), 1).replace("{1}", str(len(pages)), 1),
                         COLUMNS)
            p.add(" " * (COLUMNS - len(number)) + number, False)
        return pages

    def render(self):
        mono = Font.createSystemFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, Font.SIZE_SMALL)
        bold = Font.createSystemFont(Font.FACE_MONOSPACE, Font.STYLE_BOLD, Font.SIZE_SMALL)
        cell = max(1, mono.charWidth("M"))
        line = mono.getHeight() + 2
        margin = cell * 4
        width = cell * COLUMNS + margin * 2
        height = width * PAGE_HEIGHT_POINTS // PAGE_WIDTH_POINTS
        out = []
        for p in self.pages((height - margin * 2) // line):
            image = Image.createImage(width, height, -1)
            g = image.getGraphics()
            g.setAntiAliased(True)
            g.setAntiAliasedText(True)
            g.setColor(0x000000)
            for at, text in enumerate(p.lines):
                g.setFont(bold if p.bold[at] else mono)
                y = margin + at * line
                for i, ch in enumerate(text):
                    if ch != " ":
                        g.drawChar(ch, margin + i * cell, y)
            out.append(image)
        return out


def supported():
    return Printer.isPrintingSupported()


def button(source):
    """A Print button that prints what ``source()`` answers, or None where
    nothing prints."""
    if not supported():
        return None
    out = Button(lang.tr("Print"), "BnSecondary")
    FontImage.setMaterialIcon(out, FontImage.MATERIAL_PRINT)
    out.addActionListener(lambda evt: printIt(source()))
    return out


def printIt(report):
    if not Printer.isPrintingSupported():
        ToastBar.showErrorMessage(lang.tr("Printing is not available on this device."))
        return
    report.generatedLabel = lang.tr("Generated")
    report.pageLabel = lang.tr("Page {0} of {1}")
    report.continuedLabel = lang.tr("{0} (continued)")
    fs = FileSystemStorage.getInstance()
    path = fs.getAppHomePath() + "bastion-report.pdf"
    try:
        pdf = pdfpages.PdfPages(PAGE_WIDTH_POINTS, PAGE_HEIGHT_POINTS)
        for page in report.render():
            pdf.add(page.getRGB(), page.getWidth(), page.getHeight())
        out = fs.openOutputStream(path)
        try:
            out.write(pdf.toBytes())
        finally:
            out.close()
    except OSError as err:
        ToastBar.showErrorMessage(lang.tr("Could not print: {0}", str(err)))
        return

    def printed(result):
        fs.delete(path)
        if result.getStatus() == PrintResult.STATUS_FAILED:
            ToastBar.showErrorMessage(lang.tr("Could not print: {0}", str(result.getError())))
        elif result.getStatus() == PrintResult.STATUS_COMPLETED:
            ToastBar.showInfoMessage(lang.tr("Sent to the printer."))

    Printer.printPDF(path, printed)


def stamp(millis):
    c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    c.setTime(Date(millis))
    return (str(c.get(Calendar.YEAR)) + "-" + _two(c.get(Calendar.MONTH) + 1) + "-"
            + _two(c.get(Calendar.DAY_OF_MONTH)) + " " + _two(c.get(Calendar.HOUR_OF_DAY))
            + ":" + _two(c.get(Calendar.MINUTE)) + " UTC")


def _two(value):
    return "0" + str(value) if value < 10 else str(value)


def widths(weights, columns):
    total = sum(weights)
    room = columns - (len(weights) - 1)
    out = []
    used = 0
    for at, w in enumerate(weights):
        one = room - used if at == len(weights) - 1 else max(1, room * w // max(1, total))
        out.append(one)
        used += one
    return out


def _cells(cells, w, numeric):
    parts = []
    for at in range(len(w)):
        text = cells[at] if at < len(cells) and cells[at] is not None else ""
        text = fit(text, w[at])
        parts.append(" " * (w[at] - len(text)) + text if numeric[at] else text + " " * (w[at] - len(text)))
    return " ".join(parts).rstrip(" ")


def fit(text, width):
    if len(text) <= width:
        return text
    return text[:width] if width <= 2 else text[:width - 2] + ".."


def _pad(text, width):
    return text if len(text) >= width else text + " " * (width - len(text))
