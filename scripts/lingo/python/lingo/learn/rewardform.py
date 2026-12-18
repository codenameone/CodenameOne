"""The end of a lesson: the experience counting up, the score, the streak, and
every badge it unlocked. Finishing a course offers the certificate."""
from java.com.codename1.ui import CN, Component, Container, FontImage, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout, LayeredLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import UITimer
from java.java.lang import System
from java.java.util import Random

from lingo.learn import kit
from lingo.ui import lang, ui


def show(course, lesson, score, progress, previous):
    from lingo.learn import achievementsform, certificatesform, courseform, learnhome
    learnhome.stats = progress.stats()
    f = ui.form("", "Reward")
    f.getToolbar().hideToolbar()
    # The body carries the padding; the form only the colour.
    f.setUIID("LnLessonForm")
    f.getContentPane().setUIID("LnLessonForm")
    body = Container(BoxLayout.y())
    body.setUIID("LnReward")
    body.setScrollableY(True)
    body.setScrollVisible(False)
    body.setSafeArea(True)
    confetti = Confetti()
    hero = Container(LayeredLayout())
    trophy = kit.glyph(FontImage.MATERIAL_WORKSPACE_PREMIUM if progress.courseCompleted()
                       else FontImage.MATERIAL_EMOJI_EVENTS, "LnUnlockedIcon", 12.0)
    hero.add(confetti).add(BorderLayout.centerAbsolute(trophy))
    body.add(hero)
    body.add(ui.text(lang.tr("Course complete!") if progress.courseCompleted() else lang.tr("Lesson complete!"),
                     "LnRewardTitle"))
    body.add(ui.text(lesson.title(), "LnRewardText"))
    xp = Label("+0 XP", "LnRewardXp")
    xp.setName("xp-earned")
    body.add(xp)
    s = progress.stats()
    numbers = Container(GridLayout(1, 3))
    numbers.add(_stat(str(score) + "%", lang.tr("Score")))
    numbers.add(_stat(str(s.streak()), lang.tr("Day streak")))
    numbers.add(_stat(str(s.level()), lang.tr("Level")))
    body.add(numbers)
    goal = max(1, s.dailyGoal())
    body.add(Label(lang.tr("Daily goal met") if s.todayXp() >= goal
                   else lang.tr("{0} of {1} XP today", str(s.todayXp()), str(goal)), "LnRewardStatLabel"))
    body.add(kit.Bar("LnBarGold", min(1.0, s.todayXp() / goal)))
    if progress.unlocked() is not None:
        for badge in progress.unlocked():
            row = Container(BorderLayout())
            row.setUIID("LnVerdict")
            row.setName("unlocked-" + badge.id())
            row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(
                kit.glyph(achievementsform.icon(badge.icon()), "LnBadgeIcon", 4.4)))
            words = Container(BoxLayout.y())
            words.add(Label(lang.tr("Badge unlocked"), "LnCertKicker"))
            words.add(ui.text(badge.title(), "LnStepTitle"))
            words.add(ui.text(badge.description(), "LnStepMeta"))
            row.add(BorderLayout.CENTER, words)
            row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(Label("+" + str(badge.xp()), "LnXpChip")))
            body.add(row)
    f.add(BorderLayout.CENTER, body)
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)
    if progress.courseCompleted() and progress.certificateId():
        foot.add(ui.primary(lang.tr("View your certificate"), "certificate",
                            lambda e: certificatesform.open_(progress.certificateId(), course.title(), f)))
        foot.add(ui.link(lang.tr("Back to the course"), "continue",
                         lambda e: courseform.show(course.id(), learnhome.homeForm())))
    else:
        foot.add(ui.primary(lang.tr("Continue"), "continue",
                            lambda e: courseform.show(course.id(), learnhome.homeForm())))
    f.add(BorderLayout.SOUTH, foot)
    f.show()
    # The experience counts up rather than appearing.
    earned = progress.xpEarned()
    t0 = System.currentTimeMillis()
    state = [False]

    def tick():
        if state[0]:
            return
        t = min(1.0, (System.currentTimeMillis() - t0) / 900.0)
        xp.setText("+" + str(int(earned * (1 - (1 - t) * (1 - t)))) + " XP")
        if t >= 1:
            state[0] = True
        xp.getParent().revalidateLater()

    UITimer.timer(30, True, f, tick)
    f.registerAnimated(confetti)


def _stat(value, label):
    c = Container(BoxLayout.y())
    c.setUIID("LnRewardStat")
    c.add(Label(value, "LnRewardStatValue"))
    c.add(Label(label, "LnRewardStatLabel"))
    return c


class Confetti(Component):
    """Paper falling behind the trophy for a second and a half."""

    def __init__(self):
        super().__init__()
        r = Random(7)
        palette = [UIManager.getInstance().getComponentStyle("LnConfetti").getFgColor(),
                   0xf0524f, 0x5b5bd6, 0x0f9d8a, 0x2f8fe0, 0xff7a1a]
        self._x = []
        self._y = []
        self._speed = []
        self._colour = []
        for i in range(40):
            self._x.append(r.nextFloat())
            self._y.append(-r.nextFloat())
            self._speed.append(0.4 + r.nextFloat() * 0.6)
            self._colour.append(palette[i % len(palette)])
        self._started = System.currentTimeMillis()
        self.setFocusable(False)

    def calcPreferredSize(self):
        return Dimension(CN.getDisplayWidth(), CN.convertToPixels(34))

    def animate(self):
        return System.currentTimeMillis() - self._started < 1800

    def paint(self, g):
        t = (System.currentTimeMillis() - self._started) / 1500.0
        if t > 1.2:
            return
        s = CN.convertToPixels(1.2)
        for i in range(len(self._x)):
            yy = self._y[i] + t * self._speed[i] * 1.6
            if yy < 0 or yy > 1:
                continue
            g.setColor(self._colour[i])
            g.setAlpha(int(255 * max(0.0, 1.0 - t * 0.8)))
            g.fillRect(self.getX() + int(self._x[i] * self.getWidth()), self.getY() + int(yy * self.getHeight()),
                       s, s * 2 // 3 + i % 3)
        g.setAlpha(255)
