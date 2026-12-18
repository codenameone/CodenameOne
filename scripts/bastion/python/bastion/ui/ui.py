"""The building blocks every screen is made of, so the screens share one look
(the styles are in common/src/main/css/theme.css, the Java edition's own)."""
from java.com.codename1.components import InfiniteProgress, SpanLabel, ToastBar
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import (CN, Button, Command, Component, Container, Dialog, Display, Font, FontImage,
                                   Form, Label, TextField, Toolbar)
from java.com.codename1.ui.animations import CommonTransitions
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codename1.ui.spinner import Picker
from java.java.util import Date

from bastion.money import amounts
from bastion.security import lock, protect
from bastion.ui import lang

_SENSITIVE = "BnSensitive"
_IDS = "BnPickerIds"


def form(title, back=None):
    """A scrolling screen. With ``back``, the toolbar has a back arrow that
    runs it."""
    screen = Form(lang.tr(title), BoxLayout.y())
    screen.setUIID("BnForm")
    screen.getTextSelection().setEnabled(True)
    screen.getContentPane().setUIID("BnPage")
    screen.setScrollableY(True)
    if back is not None:
        screen.getToolbar().setBackCommand("", Toolbar.BackCommandPolicy.AS_ARROW, lambda evt: back())
    return screen


def show(screen, sensitive):
    """Shows a screen. A sensitive one (balances, card numbers, codes) is
    kept out of screenshots and the app switcher. While locked it waits
    behind the lock."""
    screen.putClientProperty(_SENSITIVE, sensitive)
    if lock.isLocked():
        lock.defer(screen)
        return
    _display(screen, sensitive)


def reshow(screen):
    show(screen, isSensitive(screen))


def isSensitive(screen):
    return screen.getClientProperty(_SENSITIVE) is not False


def showLockScreen(screen):
    """The lock covers what was there at once: no transition shows the
    screen under it sliding away."""
    screen.putClientProperty(_SENSITIVE, True)
    under = CN.getCurrentForm()
    out = None if under is None else under.getTransitionOutAnimator()
    if under is not None:
        under.setTransitionOutAnimator(CommonTransitions.createEmpty())
    screen.setTransitionInAnimator(CommonTransitions.createEmpty())
    try:
        _display(screen, True)
    finally:
        if under is not None:
            under.setTransitionOutAnimator(out)


def _display(screen, sensitive):
    protect.screen(sensitive)
    lock.watch(screen)
    screen.show()


def title(text):
    return Label(lang.tr(text), "BnTitle")


def text(value):
    return wrapped(value, "BnText")


def muted(value):
    return wrapped(value, "BnMuted")


def error():
    label = wrapped("", "BnError")
    label.setVisible(False)
    return label


def wrapped(value, uiid):
    label = SpanLabel(value)
    label.setTextUIID(uiid)
    return label


def showError(label, message):
    label.setText(message)
    label.setVisible(message is not None and len(message) > 0)
    screen = label.getComponentForm()
    if screen is not None:
        screen.revalidate()


def primary(value):
    return Button(lang.tr(value), "BnPrimary")


def secondary(value):
    return Button(lang.tr(value), "BnSecondary")


def field(hint, constraint):
    box = TextField("", lang.tr(hint), 20, constraint)
    box.setUIID("BnField")
    return box


def spacer():
    return Label(" ", "BnSpacer")


def landing(title, heading, subtitle):
    """A screen for a signed-out user: the brand band on top, a column under
    it. Answers the column; its form is the screen."""
    screen = Form(lang.tr(title), BorderLayout())
    screen.setUIID("BnForm")
    screen.getTextSelection().setEnabled(True)
    screen.getToolbar().hideToolbar()
    band = Container(BoxLayout.y(), "BnBrandBand")
    band.setSafeArea(True)
    logo = Label("", "BnBrandLogo")
    FontImage.setMaterialIcon(logo, FontImage.MATERIAL_SHIELD, 9.0)
    band.add(logo)
    band.add(wrapped(lang.tr(heading), "BnBrandTitle"))
    if subtitle is not None:
        band.add(wrapped(lang.tr(subtitle), "BnBrandText"))
    column = Container(BoxLayout.y(), "BnPage")
    column.setScrollableY(True)
    screen.add(BorderLayout.NORTH, band)
    screen.add(BorderLayout.CENTER, column)
    return column


def section(value):
    return Label(lang.tr(value), "BnLabel")


def row(title, detail, value, valueUiid, tap):
    """A list row: a title, a line of detail under it, a value or a badge at
    the end; tapping anywhere on it runs ``tap``."""
    words = Container(BoxLayout.y())
    words.add(Label(title, "BnRowTitle"))
    if detail is not None and len(detail) > 0:
        words.add(wrapped(detail, "BnRowDetail"))
    line = Container(BorderLayout(), "BnRow")
    line.add(BorderLayout.CENTER, words)
    if value is not None:
        if valueUiid is not None and valueUiid.startswith("BnBadge"):
            line.add(BorderLayout.EAST, chip(value, valueUiid))
        else:
            line.add(BorderLayout.EAST, Label(value, "BnRowValue"))
    if tap is not None:
        line.setLeadComponent(_lead(line, tap))
    return line


def chip(value, uiid):
    box = Container(FlowLayout(Component.CENTER, Component.CENTER))
    box.add(Label(value, uiid))
    return box


def _lead(line, tap):
    lead = Button()
    lead.setUIID("BnRowLead")
    lead.addActionListener(lambda evt: tap())
    line.add(BorderLayout.WEST, lead)
    return lead


def empty(value):
    return wrapped(lang.tr(value), "BnEmpty")


def across(*parts):
    """Buttons side by side when they fit the width, else stacked."""
    gap = CN.convertToPixels(_buttonGapMm())
    widest = 0
    for part in parts:
        widest = max(widest, part.getPreferredW())
    needed = widest * len(parts) + gap * (len(parts) - 1)
    room = CN.getDisplayWidth() - CN.convertToPixels(8.0)
    if needed <= room or len(parts) < 2:
        return _gridRow(gap, parts)
    column = Container(BoxLayout.y())
    if len(parts) > 2:
        column.add(parts[0])
        column.add(across(*parts[1:]))
        return column
    for part in parts:
        column.add(part)
    return column


def _gridRow(gap, parts):
    line = Container(GridLayout(1, len(parts)))
    for part in parts:
        line.add(part)
    _gaps(line, gap)
    return line


def gaps(line):
    _gaps(line, CN.convertToPixels(_buttonGapMm()))


def _gaps(line, gap):
    sideways = isinstance(line.getLayout(), GridLayout)
    count = line.getComponentCount()
    half = gap // 2
    for at in range(count):
        style = line.getComponentAt(at).getAllStyles()
        if sideways:
            style.setMarginUnitLeft(Style.UNIT_TYPE_PIXELS)
            style.setMarginUnitRight(Style.UNIT_TYPE_PIXELS)
            style.setMarginLeft(0 if at == 0 else half)
            style.setMarginRight(0 if at == count - 1 else gap - half)
        else:
            style.setMarginUnitTop(Style.UNIT_TYPE_PIXELS)
            style.setMarginTop(0 if at == 0 else gap)


def _buttonGapMm():
    value = UIManager.getInstance().getThemeConstant("bnButtonGapMm", "2")
    try:
        return float(value)
    except ValueError:
        return 2.0


def keyGroups(grouped):
    """A key or code in groups of characters, in a monospaced font, so it can
    be read out and typed in."""
    box = Container(FlowLayout(Component.CENTER))
    mono = Font.createSystemFont(Font.FACE_MONOSPACE, Font.STYLE_BOLD, Font.SIZE_LARGE)
    for group in grouped.split(" "):
        if len(group) > 0:
            label = Label(group, "BnKeyGroup")
            label.getAllStyles().setFont(mono)
            box.add(label)
    return box


def fact(title, value):
    line = Container(BoxLayout.y(), "BnRow")
    line.add(Label(title, "BnRowTitle"))
    line.add(wrapped(value, "BnRowValueWrap"))
    return line


def copyable(title, value, secret):
    """A value with a copy button: an account number, an address, an id."""
    line = Container(BorderLayout(), "BnRow")
    words = Container(BoxLayout.y())
    words.add(Label(title, "BnRowTitle"))
    shown = wrapped("" if value is None else value, "BnRowValueWrap")
    shown.setTextSelectionEnabled(True)
    words.add(shown)
    line.add(BorderLayout.CENTER, words)
    line.add(BorderLayout.EAST, copyButton(title, value, secret))
    return line


def copyButton(title, value, secret):
    button = Button("", "BnIconButton")
    FontImage.setMaterialIcon(button, FontImage.MATERIAL_CONTENT_COPY, 4.0)
    button.setAccessibilityText(lang.tr("Copy {0}", title))
    button.addActionListener(lambda evt: copy(value, secret))
    return button


def copy(value, secret):
    if value is None or len(value) == 0:
        return
    if secret:
        protect.copy(value)
        toast("Copied. The clipboard clears itself in a minute.")
    else:
        Display.getInstance().copyToClipboard(value)
        toast("Copied")


def finished(title, close):
    """The screen at the end of a flow: closed with an X, not backed out of,
    since there is nothing to go back to."""
    screen = form(title)
    done = Command.createMaterial("", FontImage.MATERIAL_CLOSE, lambda evt: close())
    screen.getToolbar().addCommandToLeftBar(done)
    screen.setBackCommand(done)
    return screen


def segments(labels, initial, chosen):
    """A segmented control. ``chosen`` gets the index, at once for
    ``initial`` and then on every tap."""
    line = Container(GridLayout(1, len(labels)), "BnSegments")
    for index, label in enumerate(labels):
        one = Button(lang.tr(label), "BnSegment")
        one.addActionListener(_segmentTap(line, index, chosen))
        line.add(one)
    _select(line, initial)
    chosen(initial)
    return line


def _segmentTap(line, index, chosen):
    def tapped(evt):
        _select(line, index)
        chosen(index)
    return tapped


def _select(line, index):
    for at in range(line.getComponentCount()):
        line.getComponentAt(at).setUIID("BnSegmentOn" if at == index else "BnSegment")
    line.repaint()


def picker(ids, labels, initialId):
    """A picker of labels that answers ids (pickedId): two accounts with one
    name stay two choices."""
    shown = distinct(labels)
    choice = Picker()
    choice.setType(Display.PICKER_TYPE_STRINGS)
    choice.setStrings(shown)
    choice.putClientProperty(_IDS, list(ids))
    if len(shown) > 0:
        choice.setSelectedStringIndex(max(0, indexOf(ids, initialId)))
    choice.setUIID("BnField")
    return choice


def pickedId(choice):
    ids = choice.getClientProperty(_IDS)
    index = choice.getSelectedStringIndex()
    return None if ids is None or index < 0 or index >= len(ids) else ids[index]


def indexOf(ids, ident):
    if ident is None:
        return -1
    for at, one in enumerate(ids):
        if one == ident:
            return at
    return -1


def distinct(labels):
    """Labels made unique, the second "Checking" becoming "Checking (2)": a
    string picker tells its choices apart by their text."""
    out = []
    for label in labels:
        value = label
        n = 1
        while value in out:
            n += 1
            value = label + " (" + str(n) + ")"
        out.append(value)
    return out


def confirm(title, body, yes):
    return Dialog.show(lang.tr(title), body, lang.tr(yes), lang.tr("Cancel"))


def toast(value):
    ToastBar.showInfoMessage(lang.tr(value))


def when(millis):
    if millis <= 0:
        return ""
    return SimpleDateFormat("MMM d, HH:mm").format(Date(millis))


def day(millis):
    return SimpleDateFormat("MMM d").format(Date(millis))


def addDetail(to, value):
    to.add(wrapped(value, "BnRowDetail"))


class _SkeletonBar(Component):
    def __init__(self, percent, mm):
        super().__init__()
        self.percent = percent
        self.mm = mm
        self.setUIID("BnSkeletonBar")

    def calcPreferredSize(self):
        return Dimension(CN.getDisplayWidth() * self.percent // 100, CN.convertToPixels(self.mm))


def loading(content):
    """Fills ``content`` with a spinner and grey placeholder cards until the
    data arrives."""
    content.removeAll()
    content.add(FlowLayout.encloseCenter(InfiniteProgress()))
    content.add(FlowLayout.encloseCenter(Label(lang.tr("Loading..."), "BnLoadingCaption")))
    for at in range(3):
        card = Container(BoxLayout.y(), "BnSkeletonCard")
        card.add(_SkeletonBar(45 if at == 1 else 60, 3.0))
        card.add(_SkeletonBar(70 if at == 2 else 35, 2.2))
        content.add(card)
    content.revalidate()


def amountHint():
    return lang.tr("Enter an amount, like {0}.", amounts.formatUnits(2500, 2, 2))


def failed(content, message, retry):
    """What a screen shows when its data did not come: why, and a button to
    ask again."""
    content.removeAll()
    shown = error()
    content.add(shown)
    showError(shown, lang.tr(message))
    again = secondary("Try again")
    again.addActionListener(lambda evt: retry())
    content.add(again)
    content.revalidate()
