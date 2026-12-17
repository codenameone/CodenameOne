"""The pieces every screen is made of. Each one is a component with a style
name from ``theme.css``; nothing here, or in any screen, sets a colour or a
font in code."""
from java.com.codename1.appkit import Skeleton
from java.com.codename1.components import SpanLabel, Switch, ToastBar
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import (Button, ButtonGroup, CN, Command, Component, Container, Display, FontImage, Form,
                                   Label, RadioButton, TextArea, TextField)
from java.com.codename1.ui.geom import Rectangle
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.java.util import Calendar, Date

from fieldline import telemetry
from fieldline.ui import lang, layouts
from fieldline.ui.statrow import StatRow

# What goes between two short facts on one line: a raised dot.
DOT = "  ·  "
# The space between an icon and the words beside it, in millimetres.
_ICON_GAP = 1.4
# The longest address that is still shown on one line.
_LONG_ADDRESS = 26


def form(title, name):
    """A screen with a title bar. ``name`` is what a test waits for; the
    title is for people and changes."""
    f = Form(title, BorderLayout())
    f.setUIID("WlForm")
    f.setName(name)
    watch(f)
    _clearOfTheStatusBar(f)
    f.addSizeChangedListener(lambda e: _clearOfTheStatusBar(f))
    return f


def _clearOfTheStatusBar(f):
    # Keeps the title bar of ``f`` under what the device draws over the top of
    # the screen -- the clock, a notch -- by the inset the device reports. The
    # strip a form reserves for the status bar is as tall as the theme makes
    # it, which says nothing of a notch; the title bar is padded by whatever
    # that strip leaves uncovered.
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
    """Gives ``label`` a material icon ``size`` millimetres tall, and the space
    between it and the label's words: without one the two touch."""
    FontImage.setMaterialIcon(label, glyph, float(size))
    label.setGap(CN.convertToPixels(_ICON_GAP))


def watch(f):
    """Has ``f`` counted as a screen each time it is shown, under its name.
    Every screen of the app is made here or handed to this function, so this
    is the one place a screen view is reported from."""
    f.addShowListener(lambda e: viewed(f.getName()))


def viewed(name):
    """Counts something that takes the place of a screen without being a
    form: a pane of the admin's console on a wide window."""
    telemetry.screen(name)


def home(name):
    """The first screen of a mode: no title bar, and layers, so that a map can
    fill the screen with the controls floating over it and the menu sliding
    in over both."""
    f = Form("", LayeredLayout())
    f.setUIID("WlForm")
    f.setName(name)
    watch(f)
    f.getToolbar().hideToolbar()
    # What is on the screen scrolls, where it needs to. The screen itself
    # does not, or it would offer to scroll the map away.
    f.setScrollable(False)
    return f


def back(f, leave):
    """Gives ``f`` a back arrow that runs ``leave``: a form to show back, or a
    function to call.

    On a desktop whose window owns the title bar there is no title bar in the
    app to carry an arrow. The command is then named, so that it is in the
    window's menu, and the screen gets a line of its own to go back from. A
    screen that has put something of its own at its top keeps it, under that
    line: a screen with no way back is one nobody can leave without a
    device's back button, and a desktop has none."""
    if isinstance(leave, Form):
        previous = leave

        def leave():
            previous.showBack()
    window = CN.isDesktop() and f.getToolbar().getParent() is None
    command = f.getToolbar().setBackCommand(lang.tr("Back") if window else "", lambda e: leave())
    if not window:
        return
    command.setDesktopMenu(Command.DESKTOP_MENU_VIEW)
    command.setDesktopShortcut("[")
    added = [False]

    def shown(e):
        if (added[0] or f.getToolbar().getParent() is not None
                or not isinstance(f.getContentPane().getLayout(), BorderLayout)):
            return
        added[0] = True
        bar = Container(BorderLayout())
        bar.setUIID("WlPaneBar")
        arrow = _button("Back", "back-bar", "WlLink", lambda e2: leave())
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
    """A column that stays a column: on a window wider than a column of text
    should be, it keeps its content in the middle rather than stretching
    every row and every button from one edge to the other."""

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
    """A column of content with the page's margins, that scrolls when it has
    to."""
    p = _Column()
    p.setUIID("WlPage")
    p.setScrollableY(True)
    p.setScrollVisible(False)
    p.setSafeArea(True)
    return p


def card():
    c = Container(BoxLayout.y())
    c.setUIID("WlCard")
    return c


def label(text, uiid):
    return Label("" if text is None else text, uiid)


def relayout(target, then=None):
    """Lays a form out after wrapped text was added to it while it is on
    screen. The first pass measures new text before it knows how wide it may
    be, and keeps that answer: a paragraph came out as one clipped line. A
    second pass, once the widths are settled, measures it again.

    ``target`` is the form, or a container: then the form it is on, or just
    the container while it is on none."""
    if not isinstance(target, Form):
        f = target.getComponentForm()
        if f is None:
            target.revalidate()
            return
        target = f
    f = target
    f.revalidate()

    def second():
        f.getContentPane().setShouldCalcPreferredSize(True)
        f.revalidate()
        if then is not None:
            then()

    CN.callSerially(second)


def text(words, uiid):
    """Text that wraps."""
    s = SpanLabel("" if words is None else words)
    s.setUIID("Container")
    s.setTextUIID(uiid)
    return s


def primary(words, name, onClick):
    return _button(words, name, "WlPrimary", onClick)


def secondary(words, name, onClick):
    return _button(words, name, "WlSecondary", onClick)


def danger(words, name, onClick):
    return _button(words, name, "WlDanger", onClick)


def link(words, name, onClick):
    return _button(words, name, "WlLink", onClick)


def round(glyph, name, onClick):
    """A round button that floats over the map."""
    b = _button("", name, "WlMapButton", onClick)
    icon(b, glyph, 4.0)
    _speak(b, name)
    return b


_SPOKEN = {"menu-open": "Menu", "closeSheet": "Close", "fitRoute": "Show the whole route",
           "askAssistant": "Assistant", "send": "Send"}


def _speak(b, name):
    # What a screen reader says for a button that shows only an icon: without
    # it VoiceOver and TalkBack announce a bare "button".
    words = _SPOKEN.get(name)
    if words is not None:
        b.setAccessibilityText(lang.tr(words))


def flat(glyph, name, onClick):
    """The same button for a bar that is a surface of its own: flat, since a
    shadow says "this floats", and on a bar nothing does."""
    b = _button("", name, "WlBarButton", onClick)
    icon(b, glyph, 4.0)
    _speak(b, name)
    return b


def action(glyph, words, name, onClick):
    """One of a row of things to do: an icon with a word under it."""
    b = _button(words, name, "WlAction", onClick)
    icon(b, glyph, 4.0)
    b.setTextPosition(Component.BOTTOM)
    b.setGap(CN.convertToPixels(0.6))
    return b


def chip(words, glyph=None):
    """A short fact in a pill: how far, how long. The icon may be None."""
    c = Label("" if words is None else words, "WlChip")
    if glyph:
        icon(c, glyph, 2.7)
    return c


def avatar(name):
    """A person, as the initials of their name in a circle."""
    a = Label("", "WlAvatar")
    # Initials are not words: looking them up would translate "OK".
    a.setShouldLocalize(False)
    a.setText(initials(name))
    return a


def initials(name):
    """The first letters of the first and last words of ``name``."""
    words = "" if name is None else name.strip()
    if not words:
        return "?"
    space = words.rfind(" ")
    first = words[0]
    return first if space < 0 or space + 1 >= len(words) else first + words[space + 1]


def toggle(name, value, flipped):
    """A switch that reports each change."""
    t = Switch()
    t.setName(name)
    t.setValue(value)
    t.addChangeListener(lambda e: flipped(t.isValue()))
    return t


def choice(name, labels, values, current, chosen, columns=None):
    """A few options side by side, one of them selected, in rows of
    ``columns`` when given. Each button is named ``name-value``. ``labels``
    are what each option is called, for people; ``values`` what each option
    is, for the code."""
    if columns is None:
        columns = len(values)
    row = Container(GridLayout((len(values) + columns - 1) // columns, columns))
    row.setUIID("WlSegments")
    group = ButtonGroup()
    for i in range(len(values)):
        value = values[i]
        option = RadioButton.createToggle(labels[i], group)
        option.setUIID("WlSegment")
        option.setName(name + "-" + value)
        option.setSelected(value == current)
        option.addActionListener(_chose(chosen, value))
        row.add(option)
    return row


def _chose(chosen, value):
    return lambda e: chosen(value)


def person(name, username, value):
    """Who a screen is about: their initials, their name, the address they
    sign in with, and under those ``value`` when there is something to say
    about them. The address wraps rather than being cut off; it is what tells
    two people with the same name apart."""
    who = Container(BorderLayout())
    who.setUIID("WlPanel")
    names = Container(BoxLayout.y())
    called = plain(name, "WlHeading")
    shrink(called, 3.0)
    signsIn = username or ""
    if len(signsIn) > _LONG_ADDRESS:
        # An address has no spaces to break at: a long one is broken where the
        # line ends, which keeps all of it readable.
        wrapped = text("", "WlMuted")
        wrapped.setShouldLocalize(False)
        wrapped.setText(signsIn)
        address = wrapped
    else:
        line = plain(signsIn, "WlMuted")
        shrink(line, 2.0)
        address = line
    names.add(called).add(address)
    if value is not None:
        names.add(FlowLayout.encloseIn(value))
    who.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(avatar(name)))
    who.add(BorderLayout.CENTER, names)
    return who


def shrink(lbl, smallest):
    """Lets ``lbl`` draw its text smaller, down to ``smallest`` millimetres,
    when it would otherwise be cut off -- and never larger than its style
    says, which is what fitting text to its space does when left alone."""
    styled = lbl.getUnselectedStyle().getFont().getPixelSize() / float(CN.convertToPixels(1.0))
    lbl.setAutoSizeMode(True)
    lbl.setMaxAutoSize(styled)
    lbl.setMinAutoSize(min(float(smallest), styled))


def refresh(f):
    """Lays ``f`` out again after its content changed while it was showing.

    Twice, the second time after the first has been drawn: text that wraps
    learns its width from the first pass, and only then knows how many lines
    it is."""
    f.revalidate()
    CN.callSerially(lambda: f.revalidate())


def section(p, title):
    """The heading over a group of settings or facts."""
    p.add(label(title, "WlSection"))


def plain(words, uiid):
    """A label for text that is a name or a number, not a word to translate."""
    lbl = Label("", uiid)
    lbl.setShouldLocalize(False)
    lbl.setText("" if words is None else words)
    return lbl


def fact(caption, value, valueUiid="WlFactValue"):
    """One line of a receipt or a record: what it is on one side, and its
    value, which is never translated, on the other."""
    f = Container(BorderLayout())
    f.setUIID("WlFact")
    f.add(BorderLayout.CENTER, label(caption, "WlFactLabel"))
    f.add(BorderLayout.EAST, plain(value, valueUiid))
    return f


def banner(glyph, title, words, iconUiid):
    """What a screen shows instead of a list with nothing in it, and at the
    top of a screen that is about one thing: a large icon, a line, and a few
    words under it."""
    b = Container(BoxLayout.y())
    b.setUIID("WlBanner")
    image = Label("", iconUiid)
    icon(image, glyph, 6.0)
    b.add(FlowLayout.encloseCenter(image))
    heading = text(title, "WlBannerTitle")
    heading.getTextComponent().setAlignment(Component.CENTER)
    b.add(heading)
    if words:
        more = text(words, "WlBannerText")
        more.getTextComponent().setAlignment(Component.CENTER)
        b.add(more)
    return b


def empty(glyph, title, words):
    return banner(glyph, title, words, "WlBannerIcon")


def list_(name):
    """A list that fills a screen: rows from edge to edge, scrolling."""
    lst = _Column()
    lst.setUIID("WlList")
    lst.setScrollableY(True)
    lst.setScrollVisible(False)
    lst.setName(name)
    # Until it is filled: every list is emptied by what fills it.
    lst.add(Skeleton(5, "WlSkeleton"))
    return lst


def pull(lst, load):
    """Has a pull down on ``lst`` fetch what is in it again, with ``load``. A
    window on a desktop is not pulled, and gets nothing."""
    if not CN.isDesktop():
        lst.addPullToRefresh(load)


def _button(words, name, uiid, onClick):
    b = Button(words, uiid)
    # The name is what a test finds the button by.
    b.setName(name)
    if onClick is not None:
        b.addActionListener(onClick)
    return b


def field(to, caption, name, hint, constraint=TextArea.ANY):
    """Adds a caption and a text field under it to ``to``, and returns the
    field."""
    f = TextField("", hint, 24, constraint)
    f.setUIID("WlField")
    f.getHintLabel().setUIID("WlFieldHint")
    f.setName(name)
    # The caption above it is what a screen reader reads for the field.
    f.setAccessibilityText(lang.tr(caption))
    to.add(label(caption, "WlLabel")).add(f)
    return f


def row(glyph, title, detail, value):
    """A row of a list: an icon, two lines of text, and something at the end.
    The icon may be None, and the last two None."""
    r = Container(BorderLayout())
    r.setUIID("WlRow")
    if glyph:
        image = Label("", "WlRowIcon")
        icon(image, glyph, 4.0)
        r.add(BorderLayout.WEST, image)
    lines = Container(BoxLayout.y())
    lines.add(label(title, "WlRowTitle"))
    if detail:
        lines.add(text(detail, "WlRowDetail"))
    r.add(BorderLayout.CENTER, lines)
    if value is not None:
        # Its own height, in the middle of the row: straight into EAST it
        # would be stretched to the height of the row.
        r.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(value))
    return r


def tap(r, name, onClick):
    """Makes the whole of ``r`` one button. The name is the button's, for a
    test to click."""
    lead = Button()
    lead.setName(name)
    lead.setHidden(True)
    lead.addActionListener(onClick)
    r.add(BorderLayout.SOUTH, lead)
    r.setLeadComponent(lead)
    return r


def day(millis):
    """A day, without the time."""
    return SimpleDateFormat("MMM d, yyyy").format(Date(millis))


def weekday(millis):
    """A day, as its weekday and date: "Monday, Nov 16"."""
    return SimpleDateFormat("EEEE, MMM d").format(Date(millis))


def when(millis):
    """A moment, as a short date and time."""
    return SimpleDateFormat("MMM d, HH:mm").format(Date(millis))


def badge(words, uiid):
    return Label(words, uiid)


def stats(columns):
    """A row of numbers, each with a caption under it, ``columns`` across: add
    them with StatRow.stat. More than ``columns`` of them run onto a further
    row."""
    return StatRow(columns)


def fail(status, message):
    """Tells the user something failed. The signature is Net.Failed's."""
    # What the server says is the server's wording; what the app says of its
    # own is translated. Looking both up costs nothing.
    ToastBar.showErrorMessage(lang.tr(message))


def failed(lst, load):
    """What a list's load ends with when it fails: the user is told, as with
    fail(), and a list still showing the outline of rows that are not coming
    shows what went wrong instead, with a way to ask again. A list that
    already has rows keeps them. ``load`` fetches the list again, or is None
    when there is no asking again."""
    def told(status, message):
        fail(status, message)
        if lst.getComponentCount() != 1 or not isinstance(lst.getComponentAt(0), Skeleton):
            return
        lst.removeAll()
        lst.add(empty(FontImage.MATERIAL_CLOUD_OFF, message, None))
        if load is not None:
            def retry(e):
                lst.removeAll()
                lst.add(Skeleton(5, "WlSkeleton"))
                lst.revalidate()
                load()
            lst.add(FlowLayout.encloseCenter(link("Try again", "retry", retry)))
        lst.revalidate()
    return told


def say(message):
    ToastBar.showInfoMessage(lang.tr(message))


_STATUS = {"UNASSIGNED": "Unassigned", "SCHEDULED": "Scheduled", "AWAITING_PARTS": "Awaiting parts",
           "BLOCKED": "Blocked", "EN_ROUTE": "En route", "ON_SITE": "On site", "COMPLETED": "Completed",
           "CANCELLED": "Cancelled"}


def status(s):
    """A job's status, in words."""
    return _STATUS.get(s, s)


def statusBadge(s):
    """The badge style a status is shown in."""
    if s == "COMPLETED":
        return "FlBadgeDone"
    if s == "EN_ROUTE" or s == "ON_SITE":
        return "FlBadgeLive"
    return "FlBadgeWarn" if s in ("UNASSIGNED", "AWAITING_PARTS", "BLOCKED") else "FlBadge"


def clock(millis):
    """A time of day, ``14:05``."""
    c = Calendar.getInstance()
    c.setTime(Date(millis))
    h = c.get(Calendar.HOUR_OF_DAY)
    m = c.get(Calendar.MINUTE)
    return ("0" if h < 10 else "") + str(h) + ":" + ("0" if m < 10 else "") + str(m)


def duration(minutes):
    """A duration, ``1 h 20 min``."""
    minutes = int(minutes)
    if minutes < 60:
        return str(minutes) + " min"
    if minutes >= 10 * 60:
        # A crew's week of driving: the minutes are noise and do not fit a
        # tile. Rounded half up, as Java's Math.round does.
        return str(int((minutes / 60.0) + 0.5)) + " h"
    return str(minutes // 60) + " h" + ("" if minutes % 60 == 0 else " " + str(minutes % 60) + " min")


def phone(e164):
    """A phone number as people read it. A North American number in E.164 (+1
    and ten digits) is grouped as (503) 555-0101; anything else is shown as
    stored, since grouping differs by country. Dialing keeps the stored
    form."""
    if e164 is None or len(e164) != 12 or not e164.startswith("+1"):
        return e164
    for c in e164[2:]:
        if c < "0" or c > "9":
            return e164
    return "(" + e164[2:5] + ") " + e164[5:8] + "-" + e164[8:]
