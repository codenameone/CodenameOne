"""The pieces every screen is made of. Each one is a component with a style
name from ``theme.css``; nothing here, or in any screen, sets a colour or a
font in code."""
from java.com.codename1.appkit import Skeleton
from java.com.codename1.components import Avatar, SpanLabel, Switch, ToastBar
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import (Button, ButtonGroup, CN, Command, Component, Container, Display, FontImage,
                                   Form, Label, RadioButton, TextArea, TextField)
from java.com.codename1.ui.geom import Rectangle
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.java.util import Date

from plaza import telemetry
from plaza.ui import lang, layouts, statrow

# What goes between two short facts on one line: a raised dot.
DOT = "  ·  "

# The space between an icon and the words beside it, in millimetres.
_ICON_GAP = 1.4
# The longest address that is still shown on one line.
_LONG_ADDRESS = 26


def form(title, name):
    """A screen with a title bar. ``name`` is what a test waits for; the title
    is for people and changes."""
    f = Form(title, BorderLayout())
    f.setUIID("PzForm")
    f.setName(name)
    watch(f)
    _clearOfTheStatusBar(f)
    f.addSizeChangedListener(lambda e: _clearOfTheStatusBar(f))
    return f


def _clearOfTheStatusBar(f):
    """Keeps the title bar of ``f`` under what the device draws over the top of
    the screen -- the clock, a notch -- the same way the map screens keep their
    floating bar under it: by the inset the device reports. The strip a form
    reserves for the status bar is as tall as the theme makes it, which says
    nothing of a notch; the title bar is padded by whatever that strip leaves
    uncovered."""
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
    FontImage.setMaterialIcon(label, glyph, size)
    label.setGap(CN.convertToPixels(_ICON_GAP))


def watch(f):
    """Has ``f`` counted as a screen each time it is shown, under its name.
    Every screen of the app is made by this module or handed to this function,
    so this is the one place a screen view is reported from."""
    f.addShowListener(lambda e: viewed(f.getName()))


def viewed(name):
    """Counts something that takes the place of a screen without being a form:
    a pane of the admin's console on a wide window."""
    telemetry.screen(name)


def home(name):
    """The first screen of a mode: no title bar, and layers, so that a map can
    fill the screen with the controls floating over it and the menu sliding in
    over both."""
    f = Form("", LayeredLayout())
    f.setUIID("PzForm")
    f.setName(name)
    watch(f)
    f.getToolbar().hideToolbar()
    # What is on the screen scrolls, where it needs to. The screen itself does
    # not, or it would offer to scroll the map away.
    f.setScrollable(False)
    return f


def back(f, leave):
    """Gives ``f`` a back arrow that returns to the form ``leave``, or runs it
    when it is a function.

    On a desktop whose window owns the title bar there is no title bar in the
    app to carry an arrow. The command is then named, so that it is in the
    window's menu, and the screen gets a line of its own to go back from. A
    screen that has put something of its own at its top keeps it, under that
    line: a screen with no way back is one nobody can leave without a device's
    back button, and a desktop has none."""
    if isinstance(leave, Form):
        previous = leave
        leave = lambda: previous.showBack()
    window = CN.isDesktop() and f.getToolbar().getParent() is None
    command = f.getToolbar().setBackCommand(lang.tr("Back") if window else "", lambda e: leave())
    if not window:
        return
    command.setDesktopMenu(Command.DESKTOP_MENU_VIEW)
    command.setDesktopShortcut("[")
    added = [False]

    def shown(e):
        if added[0] or f.getToolbar().getParent() is not None or not isinstance(f.getContentPane().getLayout(),
                                                                                  BorderLayout):
            return
        added[0] = True
        bar = Container(BorderLayout())
        bar.setUIID("PzPaneBar")
        arrow = _button("Back", "back-bar", "PzLink", lambda e2: leave())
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
    should be, it keeps its content in the middle rather than stretching every
    row and every button from one edge to the other."""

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


def page() -> Container:
    """A column of content with the page's margins, that scrolls when it has
    to."""
    p = _Column()
    p.setUIID("PzPage")
    p.setScrollableY(True)
    p.setScrollVisible(False)
    p.setSafeArea(True)
    return p


def card():
    c = Container(BoxLayout.y())
    c.setUIID("PzCard")
    return c


def label(text, uiid):
    return Label("" if text is None else text, uiid)


def text(words, uiid):
    """Text that wraps."""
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
    return _button(words, name, "PzPrimary", onClick)


def secondary(words, name, onClick):
    return _button(words, name, "PzSecondary", onClick)


def danger(words, name, onClick):
    return _button(words, name, "PzDanger", onClick)


def link(words, name, onClick):
    return _button(words, name, "PzLink", onClick)


def round(glyph, name, onClick):
    """A round button that floats over the feed."""
    b = _button("", name, "PzMapButton", onClick)
    icon(b, glyph, 4.0)
    return b


def flat(glyph, name, onClick):
    """The same button for a bar that is a surface of its own: flat, since a
    shadow says "this floats", and on a bar nothing does."""
    b = _button("", name, "PzBarButton", onClick)
    icon(b, glyph, 4.0)
    return b


def chip(words, glyph=0):
    """A short fact in a pill, such as a count. The icon may be 0."""
    c = Label("" if words is None else words, "PzChip")
    if glyph:
        icon(c, glyph, 2.7)
    return c


def avatar(name):
    """A person, as the initials of their name on a circle in a colour of
    their own, the same wherever they appear."""
    a = Avatar("" if name is None else name, None)
    a.setSize(9.0)
    # A gap on both sides, so a name beside it never touches it in either
    # reading direction.
    a.getAllStyles().setMargin(0, 0, CN.convertToPixels(1.4), CN.convertToPixels(1.4))
    return a


def initials(name):
    """The first letters of the first and last words of ``name``."""
    words = "" if name is None else name.strip()
    if not words:
        return "?"
    space = words.rfind(" ")
    first = words[0:1]
    return first if space < 0 or space + 1 >= len(words) else first + words[space + 1:space + 2]


def toggle(name, value, flipped):
    """A switch that reports each change: ``flipped(on)``."""
    s = Switch()
    s.setName(name)
    s.setValue(value)
    s.addChangeListener(lambda e: flipped(s.isValue()))
    return s


def choice(name, labels, values, current, chosen, columns=None):
    """A few options side by side, one of them selected. Each button is named
    ``name-value``. ``labels`` is what each option is called, for people;
    ``values`` what each option is, for the code; ``chosen(value)`` hears a
    tap. ``columns`` lays them out in rows of that many."""
    columns = len(values) if columns is None else columns
    row = Container(GridLayout((len(values) + columns - 1) // columns, columns))
    row.setUIID("PzSegments")
    group = ButtonGroup()
    for i in range(len(values)):
        value = values[i]
        option = RadioButton.createToggle(labels[i], group)
        option.setUIID("PzSegment")
        option.setName(name + "-" + value)
        option.setSelected(value == current)
        option.addActionListener(lambda e, value=value: chosen(value))
        row.add(option)
    return row


def person(name, username, value):
    """Who a screen is about: their initials, their name, the address they sign
    in with, and under those ``value`` when there is something to say about
    them. The address wraps rather than being cut off; it is what tells two
    people with the same name apart."""
    who = Container(BorderLayout())
    who.setUIID("PzPanel")
    names = Container(BoxLayout.y())
    called = plain(name, "PzHeading")
    shrink(called, 3.0)
    signsIn = "" if username is None else username
    if len(signsIn) > _LONG_ADDRESS:
        # An address has no spaces to break at: a long one is broken where the
        # line ends, which keeps all of it readable.
        wrapped = text("", "PzMuted")
        wrapped.setShouldLocalize(False)
        wrapped.setText(signsIn)
        address = wrapped
    else:
        address = plain(signsIn, "PzMuted")
        shrink(address, 2.0)
    names.add(called).add(address)
    if value is not None:
        names.add(FlowLayout.encloseIn(value))
    who.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(avatar(name)))
    who.add(BorderLayout.CENTER, names)
    return who


def shrink(l, smallest):
    """Lets ``l`` draw its text smaller, down to ``smallest`` millimetres, when
    it would otherwise be cut off -- and never larger than its style says,
    which is what fitting text to its space does when left alone."""
    styled = l.getUnselectedStyle().getFont().getPixelSize() / float(CN.convertToPixels(1.0))
    l.setAutoSizeMode(True)
    l.setMaxAutoSize(styled)
    l.setMinAutoSize(min(smallest, styled))


def refresh(f):
    """Lays ``f`` out again after its content changed while it was showing.

    Twice, the second time after the first has been drawn: text that wraps
    learns its width from the first pass, and only then knows how many lines it
    is."""
    f.revalidate()
    CN.callSerially(lambda: f.revalidate())


def section(page, title):
    """The heading over a group of settings or facts."""
    page.add(label(title, "PzSection"))


def plain(words, uiid):
    """A label for text that is a name or a number, not a word to translate."""
    l = Label("", uiid)
    l.setShouldLocalize(False)
    l.setText("" if words is None else words)
    return l


def fact(caption, value, valueUiid="PzFactValue"):
    """One line of a receipt or a record: what it is on one side, and its
    value, which is never translated, on the other."""
    f = Container(BorderLayout())
    f.setUIID("PzFact")
    f.add(BorderLayout.CENTER, label(caption, "PzFactLabel"))
    f.add(BorderLayout.EAST, plain(value, valueUiid))
    return f


def banner(glyph, title, words, iconUiid):
    """What a screen shows instead of a list with nothing in it, and at the top
    of a screen that is about one thing: a large icon, a line, and a few words
    under it."""
    b = Container(BoxLayout.y())
    b.setUIID("PzBanner")
    image = Label("", iconUiid)
    icon(image, glyph, 6.0)
    b.add(FlowLayout.encloseCenter(image))
    heading = text(title, "PzBannerTitle")
    heading.getTextComponent().setAlignment(Component.CENTER)
    b.add(heading)
    if words:
        detail = text(words, "PzBannerText")
        detail.getTextComponent().setAlignment(Component.CENTER)
        b.add(detail)
    return b


def empty(glyph, title, words):
    return banner(glyph, title, words, "PzBannerIcon")


def list(name):
    """A list that fills a screen: rows from edge to edge, scrolling."""
    l = _Column()
    l.setUIID("PzList")
    l.setScrollableY(True)
    l.setScrollVisible(False)
    l.setName(name)
    # Until it is filled: every list is emptied by what fills it.
    l.add(Skeleton(5, "PzSkeleton"))
    return l


def pull(l, load):
    """Has a pull down on ``l`` fetch what is in it again, with ``load``. A
    window on a desktop is not pulled, and gets nothing."""
    if not CN.isDesktop():
        l.addPullToRefresh(load)


def reasonPage(words, action, given):
    """The page that asks why, before something an admin does to someone
    else's account or post. The reason is kept with what was done, so it is not
    optional. The admin console shows it beside the list on a wide screen.
    ``action`` is what the button says, which is what will be done;
    ``given(reason)`` is told the reason."""
    p = page()
    p.add(text(words, "PzText"))
    why = field(p, "Reason", "reason", "A sentence the record will keep")
    error = text("", "PzError")
    error.setName("error")
    p.add(error)

    def confirm(e):
        reason = why.getText().strip()
        if not reason:
            error.setText(lang.tr("Say why, in a few words."))
            p.getComponentForm().revalidate()
            return
        given(reason)

    p.add(danger(action, "confirm", confirm))
    return p


def field(to, caption, name, hint, constraint=TextArea.ANY):
    """Adds a caption and a text field under it to ``to``, and returns the
    field."""
    t = TextField("", hint, 24, constraint)
    t.setUIID("PzField")
    t.getHintLabel().setUIID("PzFieldHint")
    t.setName(name)
    to.add(label(caption, "PzLabel")).add(t)
    return t


def row(glyph, title, detail, value):
    """A row of a list: an icon, two lines of text, and something at the end.
    The icon may be 0, and the last two None."""
    r = Container(BorderLayout())
    r.setUIID("PzRow")
    if glyph:
        image = Label("", "PzRowIcon")
        icon(image, glyph, 4.0)
        r.add(BorderLayout.WEST, image)
    lines = Container(BoxLayout.y())
    lines.add(label(title, "PzRowTitle"))
    if detail:
        lines.add(text(detail, "PzRowDetail"))
    r.add(BorderLayout.CENTER, lines)
    if value is not None:
        # Its own height, in the middle of the row: straight into EAST it would
        # be stretched to the height of the row.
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


def when(millis):
    """A moment, as a short date and time."""
    return SimpleDateFormat("MMM d, HH:mm").format(Date(millis))


def badge(words, uiid):
    return Label(words, uiid)


def stats(columns):
    """A row of numbers, each with a caption under it, ``columns`` across: add
    them with ``StatRow.stat``. More than ``columns`` of them run onto a
    further row."""
    return statrow.StatRow(columns)


def fail(status, message):
    """Tells the user something failed. What the server says is the server's
    wording; what the app says of its own is translated. Looking both up costs
    nothing."""
    ToastBar.showErrorMessage(lang.tr(message))


def failed(l, load):
    """What a list's load ends with when it fails: the user is told, as with
    ``fail``, and a list still showing the outline of rows that are not coming
    shows what went wrong instead, with a way to ask again. A list that already
    has rows keeps them. ``load`` fetches the list again, or None when there is
    no asking again."""
    def handler(status, message):
        fail(status, message)
        if l.getComponentCount() != 1 or not isinstance(l.getComponentAt(0), Skeleton):
            return
        l.removeAll()
        l.add(empty(FontImage.MATERIAL_CLOUD_OFF, message, None))
        if load is not None:
            def again(e):
                l.removeAll()
                l.add(Skeleton(5, "PzSkeleton"))
                l.revalidate()
                load()

            l.add(FlowLayout.encloseCenter(link("Try again", "retry", again)))
        l.revalidate()

    return handler


def say(message):
    ToastBar.showInfoMessage(lang.tr(message))
