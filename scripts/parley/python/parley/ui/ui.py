"""The pieces every screen is built from, so they all look like one app: the
form and its back arrow, pages, rows, buttons, fields, banners and the words
for a day."""
import time

from java.com.codename1.appkit import Skeleton
from java.com.codename1.components import SpanLabel, Switch, ToastBar
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import (Button, ButtonGroup, CN, Command, Component, Container, Display, FontImage,
                                   Form, Label, RadioButton, TextArea, TextField)
from java.com.codename1.ui.geom import Rectangle
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.java.util import Calendar, Date

from parley import telemetry
from parley.ui import factrow, lang, layouts, statrow

DOT = "  ·  "

_ICON_GAP = 1.4
_LONG_ADDRESS = 26


def form(title, name):
    """A screen pushed on a home screen: a title bar, a back arrow, a content
    pane in the app's own style."""
    f = Form(title, BorderLayout())
    f.setUIID("PlForm")
    f.getContentPane().setUIID("PlForm")
    f.setName(name)
    watch(f)
    fit(f)
    return f


def fit(f):
    """Keeps the title bar clear of the status bar, and the content inside the safe area."""
    _clearOfTheStatusBar(f)
    f.getContentPane().setSafeArea(True)
    f.addSizeChangedListener(lambda e: _clearOfTheStatusBar(f))


def _clearOfTheStatusBar(f):
    """The toolbar's own top padding, plus however much of the safe area the
    bar does not already clear."""
    bar = f.getToolbar()
    if bar is None:
        return
    safe = Display.getInstance().getDisplaySafeArea(Rectangle())
    covered = max(0, safe.getY())
    area = bar.getParent()
    kept = 0
    if area is not None and isinstance(area.getLayout(), BorderLayout):
        strip = area.getLayout().getNorth()
        if strip is not None and strip is not bar:
            kept = strip.getPreferredH()
    styled = UIManager.getInstance().getComponentStyle("Toolbar").getPaddingTop()
    wanted = styled + max(0, covered - kept)
    if bar.getUnselectedStyle().getPaddingTop() != wanted:
        bar.getAllStyles().setPaddingUnitTop(Style.UNIT_TYPE_PIXELS)
        bar.getAllStyles().setPaddingTop(wanted)


def icon(label, glyph, size):
    FontImage.setMaterialIcon(label, glyph, size)
    label.setGap(CN.convertToPixels(_ICON_GAP))


def watch(f):
    """Reports the screen as showing, when the user has agreed to that, and
    lets the privacy screen know the app is in use."""
    from parley.ui import privacy

    def shown(e):
        viewed(f.getName())
        privacy.shown()

    f.addShowListener(shown)


def viewed(name):
    telemetry.screen(name)


def home(name):
    """A home screen: layered, with no title bar, its content scrolling by
    itself where it needs to."""
    f = Form("", LayeredLayout())
    f.setUIID("PlForm")
    # The strips the device keeps clear at the top and bottom are the content
    # pane's; the native theme would paint them its own grey.
    f.getContentPane().setUIID("PlForm")
    f.setName(name)
    watch(f)
    f.getToolbar().hideToolbar()
    # What is on the screen scrolls, where it needs to.
    f.setScrollable(False)
    return f


def back(f, leave):
    """The title bar's back arrow, which goes to the form ``leave`` or runs it
    when it is a function."""
    # Not isinstance(leave, Form): see GAPS.md.
    if not callable(leave):
        previous = leave
        leave = lambda: previous.showBack()
    window = CN.isDesktop() and f.getToolbar().getParent() is None
    command = f.getToolbar().setBackCommand(lang.tr("Back") if window else "", lambda e: leave())
    if not window:
        return
    command.setDesktopMenu(Command.DESKTOP_MENU_VIEW)
    command.setDesktopShortcut("[")
    state = {"added": False}

    def shown(e):
        if state["added"] or f.getToolbar().getParent() is not None \
                or not isinstance(f.getContentPane().getLayout(), BorderLayout):
            return
        state["added"] = True
        bar = Container(BorderLayout())
        bar.setUIID("PlPaneBar")
        arrow = _button("Back", "back-bar", "PlLink", lambda e2: leave())
        icon(arrow, FontImage.MATERIAL_ARROW_BACK, 3.4)
        bar.add(BorderLayout.WEST, arrow)
        top = f.getContentPane().getLayout().getNorth()
        if top is None:
            f.add(BorderLayout.NORTH, bar)
        else:
            top.remove()
            both = Container(BoxLayout.y())
            both.add(bar).add(top)
            f.add(BorderLayout.NORTH, both)
        layouts.dress(bar)
        f.revalidate()

    f.addShowListener(shown)


class _Column(Container):
    """A scrolling column kept in the middle of a wide window, no wider than
    ``layouts.column()``."""

    def __init__(self):
        super().__init__(BoxLayout.y())
        self._styled = None
        self._margin = 0

    def layoutContainer(self):
        # The margin is the style's own, read once for each style the column
        # is given: what is set below replaces it.
        if self.getUIID() != self._styled:
            self._styled = self.getUIID()
            self._margin = self.getUnselectedStyle().getPaddingLeftNoRTL()
        layouts.centre(self, self._margin)
        super().layoutContainer()


def page():
    """A scrolling page of content."""
    p = _Column()
    p.setUIID("PlPage")
    p.setScrollableY(True)
    p.setScrollVisible(False)
    p.setSafeArea(True)
    return p


def card():
    c = Container(BoxLayout.y())
    c.setUIID("PlCard")
    return c


def label(text, uiid):
    return Label("" if text is None else text, uiid)


def text(words, uiid):
    l = SpanLabel("" if words is None else words)
    l.setUIID("Container")
    l.setTextUIID(uiid)
    return l


def _button(words, name, uiid, onClick):
    b = Button(words, uiid)
    # The name is what a test finds the button by.
    b.setName(name)
    if onClick is not None:
        b.addActionListener(onClick)
    return b


def primary(words, name, onClick):
    return _button(words, name, "PlPrimary", onClick)


def secondary(words, name, onClick):
    return _button(words, name, "PlSecondary", onClick)


def danger(words, name, onClick):
    return _button(words, name, "PlDanger", onClick)


def link(words, name, onClick):
    return _button(words, name, "PlLink", onClick)


def roundButton(glyph, name, onClick):
    b = _button("", name, "PlMapButton", onClick)
    icon(b, glyph, 4.0)
    return b


def flat(glyph, name, onClick):
    b = _button("", name, "PlBarButton", onClick)
    icon(b, glyph, 4.0)
    return b


def action(glyph, words, name, onClick):
    b = _button(words, name, "PlAction", onClick)
    icon(b, glyph, 4.0)
    b.setTextPosition(Component.BOTTOM)
    b.setGap(CN.convertToPixels(0.6))
    return b


def chip(words, glyph=None):
    c = Label("" if words is None else words, "PlChip")
    if glyph:
        icon(c, glyph, 2.7)
    return c


def avatar(name):
    a = Label("", "PlAvatar")
    # Initials are not words: looking them up would translate "OK".
    a.setShouldLocalize(False)
    a.setText(initials(name))
    return a


def initials(name):
    """The first letter of the first and last word of ``name``."""
    t = "" if name is None else name.strip()
    if not t:
        return "?"
    space = t.rfind(" ")
    first = t[0:1]
    return first if space < 0 or space + 1 >= len(t) else first + t[space + 1:space + 2]


def toggle(name, value, flipped):
    """A switch called ``name`` that tells ``flipped(on)`` when it changes."""
    s = Switch()
    s.setName(name)
    s.setValue(value)
    s.addChangeListener(lambda e: flipped(s.isValue()))
    return s


def choice(name, labels, values, current, chosen, columns=None):
    """Segments, one of which is on: ``chosen(value)`` hears a tap."""
    columns = len(values) if columns is None else columns
    row = Container(GridLayout((len(values) + columns - 1) // columns, columns))
    row.setUIID("PlSegments")
    group = ButtonGroup()
    # A value none of the options has -- a preference never set on this device
    # -- shows the first, which is each choice's default, rather than a row
    # with nothing chosen.
    known = current in values
    for i, value in enumerate(values):
        option = RadioButton.createToggle(labels[i], group)
        option.setUIID("PlSegment")
        # A segment that took the form's initial focus wore the focused style
        # instead of the pressed one, so the chosen option of the first row on
        # a screen looked unchosen.
        option.setFocusable(False)
        option.setName(name + "-" + value)
        option.setSelected(value == current if known else i == 0)
        option.addActionListener(lambda e, v=value: chosen(v))
        row.add(option)
    return row


def person(name, username, value):
    """An avatar, a name, the address they sign in with and, below them, a
    ``value`` component if there is one."""
    who = Container(BorderLayout())
    who.setUIID("PlPanel")
    names = Container(BoxLayout.y())
    called = plain(name, "PlHeading")
    shrink(called, 3.0)
    signsIn = "" if username is None else username
    if len(signsIn) > _LONG_ADDRESS:
        # An address has no spaces to break at: a long one is broken where the
        # line ends, which keeps all of it readable.
        wrapped = text("", "PlMuted")
        wrapped.setShouldLocalize(False)
        wrapped.setText(signsIn)
        address = wrapped
    else:
        line = plain(signsIn, "PlMuted")
        shrink(line, 2.0)
        address = line
    names.add(called).add(address)
    if value is not None:
        names.add(FlowLayout.encloseIn(value))
    who.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(avatar(name)))
    who.add(BorderLayout.CENTER, names)
    return who


def shrink(l, smallest):
    """Lets ``l`` shrink to ``smallest`` millimetres to fit its line."""
    styled = l.getUnselectedStyle().getFont().getPixelSize() / float(CN.convertToPixels(1.0))
    l.setAutoSizeMode(True)
    l.setMaxAutoSize(styled)
    l.setMinAutoSize(min(smallest, styled))


def relayout(changed):
    f = changed.getComponentForm()
    if f is not None:
        f.revalidateLater()
    else:
        changed.revalidateLater()


def refresh(f):
    """Lays ``f`` out now and once more after the pending events."""
    f.revalidate()
    CN.callSerially(lambda: f.revalidate())


def section(p, title):
    p.add(label(title, "PlSection"))


def plain(words, uiid):
    """A label whose text is never looked up as a translation: a name, a time,
    a figure."""
    l = Label("", uiid)
    l.setShouldLocalize(False)
    l.setText("" if words is None else words)
    return l


def fact(caption, value, valueUiid="PlFactValue"):
    f = factrow.FactRow(label(caption, "PlFactLabel"), plain(value, valueUiid))
    f.setUIID("PlFact")
    return f


def banner(glyph, title, words, iconUiid):
    b = Container(BoxLayout.y())
    b.setUIID("PlBanner")
    image = Label("", iconUiid)
    icon(image, glyph, 6.0)
    b.add(FlowLayout.encloseCenter(image))
    heading = text(title, "PlBannerTitle")
    heading.getTextComponent().setAlignment(Component.CENTER)
    b.add(heading)
    if words:
        body = text(words, "PlBannerText")
        body.getTextComponent().setAlignment(Component.CENTER)
        b.add(body)
    return b


def callout(glyph, title, words):
    box = Container(BorderLayout())
    box.setUIID("PlCallout")
    image = Label("", "PlCalloutIcon")
    icon(image, glyph, 3.6)
    box.add(BorderLayout.WEST, FlowLayout.encloseIn(image))
    lines = Container(BoxLayout.y())
    lines.add(label(title, "PlCalloutTitle"))
    if words:
        lines.add(text(words, "PlCalloutText"))
    box.add(BorderLayout.CENTER, lines)
    return box


def empty(glyph, title, words):
    return banner(glyph, title, words, "PlBannerIcon")


def itemList(name):
    """A scrolling list, showing a skeleton until what fills it empties it."""
    l = _Column()
    l.setUIID("PlList")
    l.setScrollableY(True)
    l.setScrollVisible(False)
    l.setName(name)
    l.add(Skeleton(5, "PlSkeleton"))
    return l


def pull(l, load):
    if not CN.isDesktop():
        l.addPullToRefresh(load)


def reason(previous, title, words, action, given):
    """A screen that asks for a sentence before it does ``action``."""
    f = form(title, "Reason")
    back(f, previous)
    f.add(BorderLayout.CENTER, reasonPage(words, action, given))
    f.show()


def reasonPage(words, action, given):
    p = page()
    p.add(text(words, "PlText"))
    why = field(p, "Reason", "reason", "A sentence the record will keep")
    error = text("", "PlError")
    error.setName("error")
    p.add(error)

    def confirmed(e):
        said = why.getText().strip()
        if not said:
            error.setText(lang.tr("Say why, in a few words."))
            p.getComponentForm().revalidate()
            return
        given(said)

    p.add(danger(action, "confirm", confirmed))
    return p


def field(to, caption, name, hint, constraint=TextArea.ANY):
    """A captioned text field, added to ``to``."""
    f = TextField("", hint, 24, constraint)
    f.setUIID("PlField")
    f.getHintLabel().setUIID("PlFieldHint")
    f.setName(name)
    to.add(label(caption, "PlLabel")).add(f)
    return f


def row(glyph, title, detail, value):
    """A row of a group: an icon, a title, a line of detail and a ``value``
    component at the far end."""
    r = Container(BorderLayout())
    r.setUIID("PlRow")
    if glyph:
        image = Label("", "PlRowIcon")
        icon(image, glyph, 4.0)
        r.add(BorderLayout.WEST, image)
    lines = Container(BoxLayout.y())
    lines.add(label(title, "PlRowTitle"))
    if detail:
        lines.add(text(detail, "PlRowDetail"))
    r.add(BorderLayout.CENTER, lines)
    if value is not None:
        # Its own height, in the middle of the row: straight into EAST it would
        # be stretched to the height of the row.
        r.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(value))
    return r


def tap(r, name, onClick):
    """Makes the whole of ``r`` a button called ``name``."""
    lead = Button()
    lead.setName(name)
    lead.setHidden(True)
    lead.addActionListener(onClick)
    if not isinstance(r.getLayout(), BorderLayout):
        # The lead goes in a border's south; any other layout is wrapped.
        r = BorderLayout.center(r)
    r.add(BorderLayout.SOUTH, lead)
    r.setLeadComponent(lead)
    return r


def day(millis):
    return SimpleDateFormat("MMM d, yyyy").format(Date(millis))


def when(millis):
    return SimpleDateFormat("MMM d, HH:mm").format(Date(millis))


def badge(words, uiid):
    return Label(words, uiid)


def stats(columns):
    return statrow.StatRow(columns)


def fail(status, message):
    """What the server says is the server's wording; what the app says of its
    own is translated. Looking both up costs nothing."""
    ToastBar.showErrorMessage(lang.tr(message))


def failed(l, load):
    """A failure handler for the list ``l``: a toast, and while the list is
    still its skeleton an empty state with a way to try again."""
    def handler(status, message):
        fail(status, message)
        if l.getComponentCount() != 1 or not isinstance(l.getComponentAt(0), Skeleton):
            return
        l.removeAll()
        l.add(empty(FontImage.MATERIAL_CLOUD_OFF, message, None))
        if load is not None:
            def again(e):
                l.removeAll()
                l.add(Skeleton(5, "PlSkeleton"))
                l.revalidate()
                load()

            l.add(FlowLayout.encloseCenter(link("Try again", "retry", again)))
        l.revalidate()

    return handler


def say(message):
    ToastBar.showInfoMessage(lang.tr(message))


def tenths(value):
    t = int(round(value * 10))
    return str(t // 10) + "." + str(t % 10)


def minutes(seconds):
    return lang.tr("{0} min", str(max(1, int(round(seconds / 60.0)))))


def _now():
    return int(time.time() * 1000)


def clock(millis):
    at = Calendar.getInstance()
    at.setTime(Date(millis))
    h = at.get(Calendar.HOUR_OF_DAY)
    m = at.get(Calendar.MINUTE)
    return ("0" if h < 10 else "") + str(h) + ":" + ("0" if m < 10 else "") + str(m)


def dayNumber(millis):
    at = Calendar.getInstance()
    at.setTime(Date(millis))
    # Month and day of the month, not DAY_OF_YEAR: see GAPS.md.
    return (at.get(Calendar.YEAR) * 16 + at.get(Calendar.MONTH)) * 32 + at.get(Calendar.DAY_OF_MONTH)


def dayLabel(millis):
    today = dayNumber(_now())
    that = dayNumber(millis)
    if that == today:
        return "Today"
    if that == dayNumber(_now() - 86400000):
        return "Yesterday"
    return SimpleDateFormat("d MMM yyyy").format(Date(millis))


def listTime(millis):
    if millis <= 0:
        return ""
    if dayNumber(millis) == dayNumber(_now()):
        return clock(millis)
    if _now() - millis < 6 * 86400000:
        return SimpleDateFormat("EEE").format(Date(millis))
    return SimpleDateFormat("d/M/yy").format(Date(millis))
