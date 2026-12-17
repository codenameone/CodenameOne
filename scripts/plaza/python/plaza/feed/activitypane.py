"""The live activity beside the feed on a tablet or a desktop: what happens to
the reader's posts as it happens, newest on top, with the running tally."""
import time

from java.com.codename1.components import Avatar
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, LayeredLayout
from java.com.codename1.ui.plaf import Style
from java.com.codename1.ui.util import UITimer

from plaza.feed import network
from plaza.ui import lang, ui, xp

_KEPT = 30


def _now():
    return int(time.time() * 1000)


def kind(frame):
    return str(frame.get("kind"))


class ActivityPane:
    def __init__(self):
        self._pane = Container(BorderLayout())
        self._rows = Container(BoxLayout.y())
        self._liked = 0
        self._answered = 0
        self._shared = 0
        self._pane.setUIID("PzActivity")
        self._pane.setName("activity")
        head = Container(BoxLayout.y())
        head.setUIID("PzActivityHead")
        head.add(Label(lang.tr("Live activity"), "PzActivityTitle"))
        self._score = Label("", "PzActivityScore")
        self._score.setShouldLocalize(False)
        self._score.setName("activity-score")
        head.add(self._score)
        self._pane.add(BorderLayout.NORTH, head)
        self._rows.setScrollableY(True)
        self._rows.setName("activity-rows")
        self._rows.add(ui.empty(FontImage.MATERIAL_BOLT, "Waiting for the crowd",
                                "Likes, answers and reposts of your posts appear here as they happen."))
        self._pane.add(BorderLayout.CENTER, self._rows)
        self._tally()

    def view(self):
        return self._pane

    def arrived(self, frame, chip):
        """Shows one live frame. Answers the points it earned. ``chip`` says
        whether to float a banner too, for a pane that is not on screen."""
        k = kind(frame)
        who = "" if frame.get("actorName") is None else str(frame.get("actorName"))
        body = "" if frame.get("body") is None else str(frame.get("body"))
        if "reaction" == k:
            points = xp.LIKE_RECEIVED
            icon = FontImage.MATERIAL_FAVORITE
            colour = 0xe11d48
            said = lang.tr("{0} liked your post", who)
            self._liked += 1
        elif "repost" == k:
            points = xp.REPOST_RECEIVED
            icon = FontImage.MATERIAL_REPEAT
            colour = 0x16a34a
            said = lang.tr("{0} reposted your post", who)
            self._shared += 1
        elif "reply" == k or "mention" == k:
            points = xp.ANSWER_RECEIVED
            icon = FontImage.MATERIAL_CHAT_BUBBLE
            colour = 0x2563eb
            said = who + ": \"" + body + "\""
            self._answered += 1
        else:
            points = 1
            icon = FontImage.MATERIAL_PERSON_ADD
            colour = network.primary()
            said = who + " " + body
        rows = self._rows
        if rows.getComponentCount() == 1:
            name = rows.getComponentAt(0).getName()
            if not (name is not None and name.startswith("activity-")):
                rows.removeAll()
        row = _row(who, icon, colour, said, points)
        row.setName("activity-" + str(_now()))
        rows.addComponent(0, row)
        while rows.getComponentCount() > _KEPT:
            rows.removeComponent(rows.getComponentAt(rows.getComponentCount() - 1))
        self._tally()
        pane = self._pane
        if pane.isVisible() and pane.getWidth() > 0 and pane.getComponentForm() is not None:
            row.setHeight(0)
            rows.animateLayout(320)
        elif chip:
            _chip(who, icon, colour, said, points)
        return points

    def _tally(self):
        self._score.setText(lang.tr("{0} likes  {1} answers  {2} reposts", str(self._liked), str(self._answered),
                                    str(self._shared)))


def _row(who, icon, colour, said, points):
    row = Container(BorderLayout())
    row.setUIID("PzActivityRow")
    face = ui.avatar(who)
    face.setSize(6.4)
    faceBox = Container(LayeredLayout())
    faceBox.add(face)
    badge = Label("", "PzActivityBadge")
    badge.getAllStyles().setBgColor(colour)
    FontImage.setMaterialIcon(badge, icon, 2.2)
    faceBox.add(badge)
    faceBox.getLayout().setInsets(badge, "auto 0 0 auto")
    row.add(BorderLayout.WEST, faceBox)
    text = ui.text(said, "PzActivityText")
    text.setShouldLocalize(False)
    plus = Label("+" + str(points) + " XP", "PzActivityXp")
    plus.setShouldLocalize(False)
    words = Container(BoxLayout.y())
    words.add(text)
    words.add(plus)
    row.add(BorderLayout.CENTER, words)
    return row


def _chip(who, icon, colour, said, points):
    """A banner that drops from the top of the screen and goes after a couple
    of seconds, for activity the reader cannot see in a pane."""
    form = CN.getCurrentForm()
    if form is None:
        return
    layer = form.getLayeredPane(ActivityPane, True)
    if not isinstance(layer.getLayout(), BoxLayout):
        layer.setLayout(BoxLayout.y())
        layer.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        layer.getAllStyles().setPaddingTop(26)
    chip = _row(who, icon, colour, said, points)
    chip.setUIID("PzActivityChip")
    chip.setName("activity-chip")
    layer.add(chip)
    chip.setY(-chip.getPreferredH() * 2)
    layer.animateLayout(380)

    def gone():
        layer.removeComponent(chip)
        layer.revalidate()

    def leave():
        chip.setHidden(True)
        layer.animateUnlayout(300, 0, gone)

    UITimer.timer(2600, False, form, leave)
