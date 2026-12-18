"""The pieces every screen is built from, so they all look like one app: the
form and its back arrow, pages, cards, rows, buttons, fields, banners, money
and distances and the words for a day."""
import math

from java.com.codename1.appkit import Skeleton
from java.com.codename1.components import SpanLabel, Switch, ToastBar
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import (Button, ButtonGroup, CN, Command, Component, Container, Display, FontImage,
                                   Form, Label, RadioButton, TextArea, TextField)
from java.com.codename1.ui.geom import Rectangle
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import RoundBorder, Style, UIManager
from java.java.util import Date

from slate import telemetry
from slate.ui import factrow, lang, layouts, statrow
from slate.ui.screen import Screen

DOT = "  ·  "

_ICON_GAP = 1.4
_LONG_ADDRESS = 26


def form(title, name):
    """A screen pushed on a home screen: a title bar, a back arrow, a
    content pane in the app's own style."""
    f = Screen(title)
    f.setUIID("SvForm")
    f.getContentPane().setUIID("SvForm")
    f.setName(name)
    watch(f)
    _clearOfTheStatusBar(f)
    f.addSizeChangedListener(lambda e: _clearOfTheStatusBar(f))
    return f


def _clearOfTheStatusBar(f):
    """Keeps the title bar's content below the clock and the notch: the
    toolbar's own top padding, plus however much of the safe area the bar
    does not already clear."""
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


def _clearOfTheNotch(f):
    safe = Display.getInstance().getDisplaySafeArea(Rectangle())
    covered = max(0, safe.getY())
    style = f.getContentPane().getAllStyles()
    if f.getContentPane().getUnselectedStyle().getPaddingTop() != covered:
        style.setPaddingUnitTop(Style.UNIT_TYPE_PIXELS)
        style.setPaddingTop(covered)


def icon(label, glyph, size):
    """A material icon on ``label``, with no gap beside it when there are no
    words: the gap counts in the centring even with nothing beside it, which
    pushes a lone icon off the middle of its circle."""
    FontImage.setMaterialIcon(label, glyph, size)
    text = label.getText()
    label.setGap(0 if not text else CN.convertToPixels(_ICON_GAP))


def watch(f):
    """Reports the screen as showing, when the user has agreed to that."""
    f.addShowListener(lambda e: viewed(f.getName()))


def viewed(name):
    telemetry.screen(name)


def home(name):
    """A home screen: layered, with no title bar, its content scrolling by
    itself where it needs to."""
    f = Form("", LayeredLayout())
    f.setUIID("SvForm")
    # The strips the device keeps clear at the top and bottom are the content
    # pane's; the native theme would paint them its own grey.
    f.getContentPane().setUIID("SvForm")
    f.setName(name)
    watch(f)
    f.getToolbar().hideToolbar()
    # With no title bar, nothing keeps the home bar out from under the clock
    # and the notch: the content pane does.
    _clearOfTheNotch(f)
    f.addSizeChangedListener(lambda e: _clearOfTheNotch(f))
    # What is on the screen scrolls, where it needs to. The screen itself does
    # not, or it would offer to scroll the map away.
    f.setScrollable(False)
    return f


def back(f, leave):
    """The title bar's back arrow, which goes to the form ``leave`` or runs it
    when it is a function. On a desktop with no title bar the way back is the
    window's menu, and a bar of the screen's own names the screen."""
    if isinstance(leave, Form):
        previous = leave
        leave = lambda: previous.showBack()
    window = CN.isDesktop() and f.getToolbar().getParent() is None
    command = f.getToolbar().setBackCommand(lang.tr("Back") if window else "", lambda e: leave())
    if not window:
        arrow = f.getToolbar().findCommandComponent(command)
        if arrow is not None:
            arrow.setAccessibilityText(lang.tr("Back"))
            arrow.setName("back")
        return
    command.setDesktopMenu(Command.DESKTOP_MENU_VIEW)
    command.setDesktopShortcut("[")
    state = {"added": False}

    def shown(e):
        # A docked screen keeps its content in a body beside the menu, and
        # that body is where its own top is.
        holder = f.body() if isinstance(f, Screen) else f.getContentPane()
        if state["added"] or f.getToolbar().getParent() is not None or not isinstance(holder.getLayout(),
                                                                                        BorderLayout):
            return
        state["added"] = True
        bar = Container(BorderLayout())
        bar.setUIID("SvPaneBar")
        # No arrow: a desktop app is left through its sidebar, and Back is in
        # the window's menu with its shortcut. The window's title bar names the
        # app, not the screen, so the screen's name goes on a line of its own.
        title = f.getTitle()
        if title:
            bar.add(BorderLayout.CENTER, plain(title, "SvPaneTitle"))
        top = holder.getLayout().getNorth()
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
    p.setUIID("SvPage")
    p.setScrollableY(True)
    p.setScrollVisible(False)
    p.setSafeArea(True)
    return p


def card():
    c = Container(BoxLayout.y())
    c.setUIID("SvCard")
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
    return _button(words, name, "SvPrimary", onClick)


def secondary(words, name, onClick):
    return _button(words, name, "SvSecondary", onClick)


def danger(words, name, onClick):
    return _button(words, name, "SvDanger", onClick)


def link(words, name, onClick):
    return _button(words, name, "SvLink", onClick)


def roundButton(glyph, name, onClick):
    """A round button on a map."""
    b = _button("", name, "SvMapButton", onClick)
    icon(b, glyph, 4.0)
    return b


def dock(action):
    """``action`` pinned at the bottom of a screen, clear of the home bar."""
    d = Container(BorderLayout())
    d.setUIID("SvDock")
    d.setSafeArea(True)
    d.add(BorderLayout.CENTER, action)
    return d


def flat(glyph, spoken, name, onClick):
    """An icon button for a bar."""
    b = _button("", name, "SvBarButton", onClick)
    icon(b, glyph, 4.0)
    b.setAccessibilityText(lang.tr(spoken))
    return b


def action(glyph, words, name, onClick):
    """An icon over its caption."""
    b = _button(words, name, "SvAction", onClick)
    icon(b, glyph, 4.0)
    b.setTextPosition(Component.BOTTOM)
    b.setGap(CN.convertToPixels(0.6))
    return b


def chip(words, glyph=None):
    c = Label("" if words is None else words, "SvChip")
    if glyph:
        icon(c, glyph, 2.7)
    return c


def _javaHash(s):
    """What Java's ``String.hashCode`` says: one colour per person must not
    change between runs, which Python's randomized ``hash`` would."""
    h = 0
    for c in s:
        h = (h * 31 + ord(c)) & 0xFFFFFFFF
    return h


def avatar(name):
    a = Label("", "SvAvatar")
    # Initials are not words: looking them up would translate "OK".
    a.setShouldLocalize(False)
    a.setText(initials(name))
    # One colour per person, so two people with the same initials still read
    # as two people.
    palette = [0xdc3418, 0x7c4dff, 0x1f9d6b, 0x2f6fd6, 0xe08a00, 0xc2185b]
    h = 0 if name is None else _javaHash(name)
    a.getAllStyles().setBorder(RoundBorder.create().color(palette[(h & 0x7fffffff) % len(palette)]))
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


def _options(kind, uiid, name, labels, values, current, chosen):
    group = ButtonGroup()
    options = []
    for i, value in enumerate(values):
        option = RadioButton.createToggle(labels[i], group)
        option.setUIID(uiid)
        option.setName(name + "-" + value)
        option.setSelected(value == current)
        option.addActionListener(lambda e, v=value: chosen(v))
        options.append(option)
    return options


def choice(name, labels, values, current, chosen, columns=None):
    """Segments, one of which is on: ``chosen(value)`` hears a tap."""
    columns = len(values) if columns is None else columns
    row = Container(GridLayout((len(values) + columns - 1) // columns, columns))
    row.setUIID("SvSegments")
    for option in _options("segment", "SvSegment", name, labels, values, current, chosen):
        row.add(option)
    return row


def pills(name, labels, values, current, chosen):
    """A row of pills that scrolls sideways, one of which is on."""
    row = Container(BoxLayout.x())
    row.setUIID("SvPills")
    row.setScrollableX(True)
    row.setScrollVisible(False)
    for option in _options("pill", "SvPill", name, labels, values, current, chosen):
        row.add(option)
    return row


def person(name, username, value):
    """An avatar, a name, the address they sign in with and, below them, a
    ``value`` component if there is one."""
    who = Container(BorderLayout())
    who.setUIID("SvPanel")
    names = Container(BoxLayout.y())
    called = plain(name, "SvHeading")
    shrink(called, 3.0)
    signsIn = "" if username is None else username
    if len(signsIn) > _LONG_ADDRESS:
        # An address has no spaces to break at: a long one is broken where the
        # line ends, which keeps all of it readable.
        wrapped = text("", "SvMuted")
        wrapped.setShouldLocalize(False)
        wrapped.setText(signsIn)
        address = wrapped
    else:
        line = plain(signsIn, "SvMuted")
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
    p.add(label(title, "SvSection"))


def plain(words, uiid):
    """A label whose text is never looked up as a translation: a name, a
    time, a figure."""
    l = Label("", uiid)
    l.setShouldLocalize(False)
    l.setText("" if words is None else words)
    return l


def fact(caption, value, valueUiid="SvFactValue"):
    f = factrow.FactRow(label(caption, "SvFactLabel"), plain(value, valueUiid))
    f.setUIID("SvFact")
    return f


def banner(glyph, title, words, iconUiid):
    b = Container(BoxLayout.y())
    b.setUIID("SvBanner")
    image = Label("", iconUiid)
    icon(image, glyph, 6.0)
    b.add(FlowLayout.encloseCenter(image))
    heading = text(title, "SvBannerTitle")
    heading.getTextComponent().setAlignment(Component.CENTER)
    b.add(heading)
    if words:
        body = text(words, "SvBannerText")
        body.getTextComponent().setAlignment(Component.CENTER)
        b.add(body)
    return b


def callout(glyph, title, words):
    box = Container(BorderLayout())
    box.setUIID("SvCallout")
    image = Label("", "SvCalloutIcon")
    icon(image, glyph, 3.6)
    box.add(BorderLayout.WEST, FlowLayout.encloseIn(image))
    lines = Container(BoxLayout.y())
    lines.add(label(title, "SvCalloutTitle"))
    if words:
        lines.add(text(words, "SvCalloutText"))
    box.add(BorderLayout.CENTER, lines)
    return box


def empty(glyph, title, words):
    return banner(glyph, title, words, "SvBannerIcon")


def itemList(name):
    """A scrolling list that shows a skeleton until what fills it arrives."""
    l = _Column()
    l.setUIID("SvList")
    l.setScrollableY(True)
    l.setScrollVisible(False)
    l.setName(name)
    # Until it is filled: every list is emptied by what fills it.
    l.add(Skeleton(5, "SvSkeleton"))
    return l


def pull(l, load):
    """Pull to refresh, where there is a finger to pull with."""
    if not CN.isDesktop():
        l.addPullToRefresh(load)


def reason(previous, title, words, action, given):
    """A screen that asks for a few words of why before ``action`` goes ahead;
    ``given(reason)`` is told them."""
    f = form(title, "Reason")
    back(f, previous)
    f.add(BorderLayout.CENTER, reasonPage(words, action, given))
    f.show()


def reasonPage(words, action, given):
    p = page()
    p.add(text(words, "SvText"))
    why = field(p, "Reason", "reason", "A sentence the record will keep")
    error = text("", "SvError")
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
    f.setUIID("SvField")
    f.getHintLabel().setUIID("SvFieldHint")
    f.setName(name)
    to.add(label(caption, "SvLabel")).add(f)
    return f


def row(glyph, title, detail, value):
    """A row of a group: an icon, a title, a line of detail and a ``value``
    component at the far end."""
    r = Container(BorderLayout())
    r.setUIID("SvRow")
    if glyph:
        image = Label("", "SvRowIcon")
        icon(image, glyph, 4.0)
        r.add(BorderLayout.WEST, image)
    lines = Container(BoxLayout.y())
    lines.add(label(title, "SvRowTitle"))
    if detail:
        lines.add(text(detail, "SvRowDetail"))
    r.add(BorderLayout.CENTER, lines)
    if value is not None:
        # Its own height, in the middle of the row: straight into EAST it would
        # be stretched to the height of the row.
        r.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(value))
    return r


def tap(r, name, onClick):
    """Makes the whole of ``r`` a button called ``name``."""
    lead = Button("", "SvLead")
    lead.setName(name)
    lead.setAccessibilityText(", ".join(_spoken(r, [])))
    lead.addActionListener(onClick)
    if not isinstance(r.getLayout(), BorderLayout):
        # The lead goes in a border's south; any other layout is wrapped.
        r = BorderLayout.center(r)
    r.add(BorderLayout.SOUTH, lead)
    r.setLeadComponent(lead)
    return r


def _spoken(parent, out):
    for i in range(parent.getComponentCount()):
        child = parent.getComponentAt(i)
        words = None
        if isinstance(child, Label):
            words = child.getText()
        elif isinstance(child, SpanLabel):
            words = child.getText()
        elif isinstance(child, Container):
            _spoken(child, out)
        if words:
            out.append(words)
    return out


def day(millis):
    return SimpleDateFormat("MMM d, yyyy").format(Date(millis))


def weekday(millis):
    return SimpleDateFormat("EEEE, MMM d").format(Date(millis))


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
                l.add(Skeleton(5, "SvSkeleton"))
                l.revalidate()
                load()

            l.add(FlowLayout.encloseCenter(link("Try again", "retry", again)))
        l.revalidate()

    return handler


def say(message):
    ToastBar.showInfoMessage(lang.tr(message))


_currency = None


def setCurrency(code):
    global _currency
    _currency = code


def money(cents, currency=None):
    """An amount, with its currency's sign where there is a common one."""
    if not currency:
        # Menus, options and carts carry no currency of their own: they are in
        # the one the server is configured for (slate.currency).
        currency = _currency
    whole = abs(cents) // 100
    part = abs(cents) % 100
    sign = "-" if cents < 0 else ""
    amount = _grouped(whole) + "." + ("0" if part < 10 else "") + str(part)
    if not currency or currency == "USD":
        return sign + "$" + amount
    symbol = _symbol(currency)
    return sign + amount + " " + currency if symbol is None else sign + symbol + amount


def _symbol(currency):
    """The common currencies by their sign, so a stat tile fits what "3,339 GBP"
    was cut off from. Anything else keeps its code, which is never wrong."""
    return {"GBP": "£", "EUR": "€", "ILS": "₪", "JPY": "¥"}.get(currency)


def _grouped(whole):
    """Thousands grouped with commas, "1,187": a dashboard's figures are read
    at a glance."""
    digits = str(whole)
    out = []
    for i, c in enumerate(digits):
        if i > 0 and (len(digits) - i) % 3 == 0:
            out.append(",")
        out.append(c)
    return "".join(out)


def moneyShort(cents, currency=None):
    whole = abs(cents) // 100
    if whole >= 1000:
        sign = "-" if cents < 0 else ""
        unit = "m" if whole >= 1000000 else "k"
        amount = tenths(whole / (1000000.0 if whole >= 1000000 else 1000.0))
        if amount.endswith(".0"):
            amount = amount[:-2]
        return sign + money(100, currency).replace("1.00", amount + unit)
    full = money(cents, currency)
    return full.replace(".00", "") if cents % 100 == 0 else full


def _round(value):
    """Java's ``Math.round``: halves go up."""
    return int(math.floor(value + 0.5))


def distance(meters):
    from slate import prefs
    if prefs.UNITS_MILES == prefs.units():
        feet = meters * 3.28084
        if feet < 900:
            return lang.tr("{0} ft", str(_round(feet / 50.0) * 50))
        return lang.tr("{0} mi", tenths(meters / 1609.344))
    if meters < 950:
        return lang.tr("{0} m", str(_round(meters / 50.0) * 50))
    return lang.tr("{0} km", tenths(meters / 1000.0))


def tenths(value):
    t = _round(value * 10.0)
    return str(t // 10) + "." + str(t % 10)


def minutes(seconds):
    return lang.tr("{0} min", str(max(1, _round(seconds / 60.0))))
