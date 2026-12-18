"""Live classes with a teacher: scheduled ones to book a seat in, and the
ones on air now to walk into."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import Button, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.lingo.api import Languages
from java.java.util import Date

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui


def build(home):
    from lingo.learn import learnhome
    page = Container(BoxLayout.y())
    page.setUIID("LnCanvas")
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setSafeArea(True)
    page.setName("live")
    page.add(Label(lang.tr("Live classes"), "LnScreenTitle"))
    page.add(ui.text(lang.tr("Small groups with a real teacher, on video."), "LnScreenText"))
    found = Container(BoxLayout.y())
    found.add(Skeleton(3, "LnSkeleton"))
    page.add(found)

    def loaded(sessions):
        found.removeAll()
        count = 0
        for s in sessions:
            if s.state() != "ended":
                found.add(card(home, s))
                count += 1
        if count == 0:
            found.add(ui.empty(FontImage.MATERIAL_SENSORS, lang.tr("Nothing scheduled"),
                               lang.tr("Creators schedule live classes from their studio.")))
        page.revalidate()

    api.community().sessions(Net.to(loaded, ui.failed(found, None)))
    ui.pull(page, lambda: learnhome.showTab(learnhome.LIVE))
    return page


def card(origin, s):
    """A session as a card: its date, what it is, who teaches, and what to
    do."""
    from lingo.live import liveroom
    c = Container(BorderLayout())
    c.setUIID("LnLiveCard")
    c.setName("session-" + s.id())
    date = Container(BoxLayout.y())
    date.setUIID("LnLiveDate")
    live = s.state() == "live"
    if live:
        date.add(kit.glyph(FontImage.MATERIAL_SENSORS, "LnLiveDay", 5.0))
        date.add(Label(lang.tr("NOW"), "LnLiveWhen"))
    else:
        date.add(Label(SimpleDateFormat("EEE").format(Date(s.startsAt())), "LnLiveDay"))
        date.add(Label(SimpleDateFormat("HH:mm").format(Date(s.startsAt())), "LnLiveWhen"))
    c.add(BorderLayout.WEST, date)
    words = Container(BoxLayout.y())
    tags = Container(BoxLayout.x())
    tags.add(Label(lang.tr("LIVE") if live else lang.tr("SOON"), "LnLiveBadge" if live else "LnSoonBadge"))
    words.add(tags)
    words.add(ui.text(s.title(), "LnStepTitle"))
    words.add(ui.text(s.hostName() + ui.DOT + Languages.name(s.language()) + " " + s.level() + ui.DOT
                      + ui.duration(s.minutes()), "LnStepMeta"))
    left = max(0, s.seats() - s.booked())
    if s.joined():
        seats = lang.tr("You have a seat")
    elif s.mine():
        seats = lang.tr("You host this")
    else:
        seats = lang.tr("{0} of {1} seats left", str(left), str(s.seats()))
    words.add(Label(seats, "LnStepMeta"))
    c.add(BorderLayout.CENTER, words)
    action = None
    if live and (s.joined() or s.mine()):
        action = Button(lang.tr("Join"), "LnLiveBadge")
        action.addActionListener(lambda e: liveroom.enter(s, origin))
    elif not (s.joined() or s.mine()) and left > 0:
        action = Button(kit.money(s.priceCents()) if s.priceCents() > 0 else lang.tr("Book"), "LnSoonBadge")
        action.addActionListener(lambda e: book(s, origin))
    if action is not None:
        action.setName("book-" + s.id())
        c.add(BorderLayout.EAST, BorderLayout.centerAbsolute(action))
    return c


def book(s, origin):
    from lingo.learn import checkout, learnhome

    def seated():
        ui.say(lang.tr("Your seat is booked. We'll remind you."))
        learnhome.showTab(learnhome.LIVE)

    if s.priceCents() > 0:
        checkout.show("live", s.id(), s.priceCents(), s.title(), lang.tr("Live with {0}", s.hostName()),
                      lambda receipt: seated())
    else:
        api.community().join(s.id(), Net.to(lambda joined: seated(), ui.fail))
