"""The mission editor: the battle's rules, the decks, the scripted waves, the
story told over it and what it pays."""
from java.com.codename1.ui import CN, Container, Dialog, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.skirmish.rules import Arena, CardDef, Deck, Match, MatchRules
from java.com.codenameone.examples.skirmish.rules.forge import DialogStep, MissionDef, Validator

from skirmish.forge import fields, missionplay, packeditor
from skirmish.ui import cardart, ui

_OBJECTIVES = ["Win the battle", "Defend the castle", "Raid: win crowns"]
_LANES = ["Left lane", "Middle lane", "Right lane"]
_DEPTHS = ["At the river", "Middle", "Back line"]
_SPEAKERS = ["elda", "knight", "barbarian", "rogue_hooded"]
_SPEAKER_NAMES = ["Elda", "Knight", "Barbarian", "Rogue"]
_BOTS = ["Slow", "Steady", "Quick", "Relentless"]
_BOT_TICKS = [40, 20, 12, 6]


def create():
    m = MissionDef()
    mid = "mission"
    n = 2
    while packeditor.pack.mission(mid) is not None:
        mid = "mission-%d" % n
        n += 1
    m.id = mid
    m.name = "New mission"
    m.enemyDeck = Deck.starter()
    packeditor.pack.missions.add(m)
    _Editor(packeditor.pack.missions.size() - 1).show()


def edit(index):
    _Editor(index).show()


def clock(tick):
    s = tick // Match.TICKS_PER_SECOND
    return "%d:%s%d" % (s // 60, "0" if s % 60 < 10 else "", s % 60)


def _speakerName(sid):
    return _SPEAKER_NAMES[fields.indexOf(_SPEAKERS, sid)]


def _laneName(a, lane):
    if a.laneCount() == 1:
        return 1
    if a.laneCount() == 2:
        return 0 if lane == 0 else 2
    return lane


class _Editor:
    def __init__(self, index):
        self._index = index
        self._m = packeditor.pack.missions.get(index)

    def _arena(self):
        a = packeditor.pack.arena(self._m.arena)
        return Arena.CLASSIC if a is None else a

    def _botIndex(self):
        for i in range(len(_BOT_TICKS)):
            if self._m.botThinkTicks >= _BOT_TICKS[i]:
                return i
        return len(_BOT_TICKS) - 1

    def show(self):
        m = self._m
        p = packeditor.pack
        f = ui.form("Mission", "missionEditor")
        ui.back(f, packeditor.show)
        f.add(ui.wood("Test play", "missionTest",
                      lambda e: packeditor.save(lambda: missionplay.start(p, m.id, True, self.show))))

        def _then_objective(v):
            m.objective = v
            self.show()

        def _set_name(v):
            m.name = v

        def _set_briefing(v):
            m.briefing = v

        def _set_objectiveCount(v):
            m.objectiveCount = v

        def _set_seconds(v):
            m.seconds = v

        def _set_doubleElixirFromSecond(v):
            m.doubleElixirFromSecond = v

        def _set_playerStartElixir(v):
            m.playerStartElixir = v

        def _set_playerElixirPercent(v):
            m.playerElixirPercent = v

        def _set_kingsAsleep(v):
            m.kingsAsleep = v

        def _set_enemyStartElixir(v):
            m.enemyStartElixir = v

        def _set_enemyElixirPercent(v):
            m.enemyElixirPercent = v

        def _set_twoStarTowers(v):
            m.twoStarTowers = v

        def _set_threeStarSeconds(v):
            m.threeStarSeconds = v

        def _set_rewardCoins(v):
            m.rewardCoins = v

        def _set_rewardXp(v):
            m.rewardXp = v

        f.add(fields.text("Name", "missionName", m.name, 40, _set_name))
        f.add(fields.area("Briefing", "missionBriefing", m.briefing, Validator.MAX_LONG_TEXT, _set_briefing))

        f.add(ui.label("The battle", "SectionTitle"))
        arenaIds = ["classic"]
        arenaNames = ["Classic field"]
        for a in p.arenas:
            arenaIds.append(a.id())
            arenaNames.append(a.name())

        def setArena(v):
            m.arena = arenaIds[v]

        f.add(fields.choice("Arena", "missionArena", arenaNames,
                            max(0, arenaIds.index(m.arena) if m.arena in arenaIds else 0), setArena))
        f.add(fields.choice("Goal", "missionGoal", _OBJECTIVES, m.objective, _then_objective))
        if m.objective == MatchRules.RAID:
            f.add(fields.stepper("Crowns to win", "missionCrowns", m.objectiveCount, 1, 3, 1, "",
                                 _set_objectiveCount))
        if m.objective == MatchRules.DEFEND:
            f.add(fields.help("The player wins by keeping their castle standing until the clock runs out."))
        f.add(fields.stepper("Length", "missionSeconds", m.seconds, 30, 600, 15, " s", _set_seconds))
        f.add(fields.stepper("Double elixir from", "missionDouble", m.doubleElixirFromSecond, 0, 600, 15, " s",
                             _set_doubleElixirFromSecond))
        f.add(fields.stepper("Your starting elixir", "missionElixir0", m.playerStartElixir, 0, 10, 1, "",
                             _set_playerStartElixir))
        f.add(fields.stepper("Your elixir rate", "missionRate0", m.playerElixirPercent, 25, 400, 25, "%",
                             _set_playerElixirPercent))
        f.add(fields.check("Castles wake only when hit", "missionAsleep", m.kingsAsleep, _set_kingsAsleep))

        f.add(ui.label("Your deck", "SectionTitle"))

        def fixedDeck(v):
            m.playerDeck = Deck.starter() if v else None
            self.show()

        f.add(fields.check("Fixed deck for this mission", "missionFixedDeck", m.playerDeck is not None, fixedDeck))
        if m.playerDeck is not None:
            f.add(self._deckRow(m.playerDeck, "missionPlayerDeck", True))
        else:
            f.add(fields.help("The player brings their own deck."))

        f.add(ui.label("The enemy", "SectionTitle"))

        def botPlays(v):
            m.enemyDeck = Deck.starter() if v else None
            self.show()

        f.add(fields.check("The bot plays a deck", "missionBot", m.enemyDeck is not None, botPlays))
        if m.enemyDeck is not None:
            def setBot(v):
                m.botThinkTicks = _BOT_TICKS[v]

            f.add(self._deckRow(m.enemyDeck, "missionEnemyDeck", False))
            f.add(fields.choice("Bot", "missionBotSpeed", _BOTS, self._botIndex(), setBot))
            f.add(fields.stepper("Enemy starting elixir", "missionElixir1", m.enemyStartElixir, 0, 10, 1, "",
                                 _set_enemyStartElixir))
            f.add(fields.stepper("Enemy elixir rate", "missionRate1", m.enemyElixirPercent, 25, 400, 25, "%",
                                 _set_enemyElixirPercent))
        self._waves(f)

        f.add(ui.label("Story", "SectionTitle"))
        f.add(fields.help("Lines said during the battle. A line that stops the clock waits for the player "
                          "to tap Next."))
        for i in range(m.dialog.size()):
            s = m.dialog.get(i)
            f.add(_line(clock(s.tick) + "  " + _speakerName(s.speaker) + ("" if s.freeze else " (in passing)"),
                        s.text, "line-%d" % i, (lambda at: lambda: self._removeLine(at))(i)))
        f.add(ui.stone("Add a line", "addLine", lambda e: self._addLine()))

        f.add(ui.label("Stars and rewards", "SectionTitle"))
        f.add(fields.stepper("Second star: towers left", "missionTwoStar", m.twoStarTowers, 0, 6, 1, "",
                             _set_twoStarTowers))
        f.add(fields.stepper("Third star: win within", "missionThreeStar", m.threeStarSeconds, 0, 600, 15, " s",
                             _set_threeStarSeconds))
        f.add(fields.help("0 seconds: the third star is for losing no tower at all."))
        f.add(fields.stepper("Coins", "missionCoins", m.rewardCoins, 0, Validator.MAX_REWARD_COINS, 10, "",
                             _set_rewardCoins))
        f.add(fields.stepper("Experience", "missionXp", m.rewardXp, 0, Validator.MAX_REWARD_XP, 5, "",
                             _set_rewardXp))
        f.add(fields.help("Paid once per star won. Community missions pay at most a little, so nobody farms "
                          "their own; official ones pay what is set here."))

        def delete(e):
            packeditor.pack.missions.remove(self._index)
            packeditor.show()

        f.add(ui.row(ui.stone("Done", "missionDone", lambda e: packeditor.show()),
                     ui.stone("Delete mission", "missionDelete", delete)))
        f.show()

    def _removeLine(self, at):
        self._m.dialog.remove(at)
        self.show()

    def _removeWave(self, at):
        self._m.waves.remove(at)
        self.show()

    def _waves(self, f):
        """The scripted waves, in time order: each a card the enemy plays at
        a second of the battle, whatever the bot is doing."""
        m = self._m
        f.add(ui.label("Waves", "SectionTitle"))
        for i in range(m.waves.size()):
            w = m.waves.get(i)
            c = packeditor.pack.cardSet().get(w.card)
            f.add(_line(clock(w.tick) + "  " + (w.card if c is None else c.name), self._where(w), "wave-%d" % i,
                        (lambda at: lambda: self._removeWave(at))(i)))
        f.add(ui.stone("Add a wave", "addWave", lambda e: self._addWave()))

    def _where(self, w):
        a = self._arena()
        return _LANES[min(len(_LANES) - 1, _laneName(a, a.laneOf(w.x)))]

    def _addWave(self):
        m = self._m
        cards = list(packeditor.pack.cardSet().playable())
        names = [c.name for c in cards]
        v = [10, 0, 0, 0]
        d = Dialog("Add a wave", BoxLayout.y())

        def put(i):
            def set_(x):
                v[i] = x
            return set_

        d.add(fields.stepper("At", "waveSecond", v[0], 0, m.seconds, 5, " s", put(0)))
        d.add(fields.choice("Card", "waveCard", names, 0, put(1)))
        a = self._arena()
        lanes = [_LANES[_laneName(a, i)] for i in range(a.laneCount())]
        d.add(fields.choice("Lane", "waveLane", lanes, 0, put(2)))
        d.add(fields.choice("Where", "waveDepth", _DEPTHS, 0, put(3)))

        def add(e):
            d.dispose()
            # The enemy's half is the top: y runs from its back line to the
            # river.
            top = a.riverTop()
            y = top - Arena.TILE * 2 if v[3] == 0 else top // 2 if v[3] == 1 else Arena.TILE * 3
            tick = v[0] * Match.TICKS_PER_SECOND
            m.waves.add(self._insertAt(tick), MatchRules.Wave(tick, 1, cards[v[1]].id, a.laneX(v[2]), y))
            self.show()

        d.add(ui.wood("Add", "waveAdd", add))
        d.add(ui.stone("Cancel", "waveCancel", lambda e: d.dispose()))
        d.show()

    def _insertAt(self, tick):
        i = 0
        waves = self._m.waves
        while i < waves.size() and waves.get(i).tick <= tick:
            i += 1
        return i

    def _addLine(self):
        m = self._m
        s = DialogStep()
        s.text = ""
        second = [0]
        d = Dialog("Add a line", BoxLayout.y())

        def setSecond(x):
            second[0] = x

        def setSpeaker(x):
            s.speaker = _SPEAKERS[x]

        def setText(x):
            s.text = x

        def setFreeze(x):
            s.freeze = x

        d.add(fields.stepper("At", "lineSecond", 0, 0, m.seconds, 5, " s", setSecond))
        d.add(fields.choice("Who", "lineSpeaker", _SPEAKER_NAMES, 0, setSpeaker))
        d.add(fields.area("Says", "lineText", "", Validator.MAX_TEXT, setText))
        d.add(fields.check("Stop the clock", "lineFreeze", True, setFreeze))

        def add(e):
            if len(s.text.strip()) == 0:
                return
            d.dispose()
            s.tick = second[0] * Match.TICKS_PER_SECOND
            i = 0
            while i < m.dialog.size() and m.dialog.get(i).tick <= s.tick:
                i += 1
            m.dialog.add(i, s)
            self.show()

        d.add(ui.wood("Add", "lineAdd", add))
        d.add(ui.stone("Cancel", "lineCancel", lambda e: d.dispose()))
        d.show()

    def _deckRow(self, deck, name, player):
        """A deck as a row of small cards; a tap opens the picker."""
        row = Container(BoxLayout.x())
        row.setScrollableX(True)
        w = CN.convertToPixels(9)
        cardart.use(packeditor.pack.cardSet())
        for cid in deck:
            row.add(Label(cardart.card(cid, w, False), "Container"))
        cardart.use(None)
        pick = ui.stone("Choose cards", name, lambda e: self._pickDeck(player))
        return BoxLayout.encloseY(row, pick)

    def _pickDeck(self, player):
        m = self._m
        cards = list(packeditor.pack.cardSet().playable())
        now = m.playerDeck if player else m.enemyDeck
        chosen = list(now)
        d = Dialog("Choose %d cards" % Deck.SIZE, BoxLayout.y())
        d.setScrollableY(True)

        def toggler(cid):
            def toggle(v):
                if v:
                    chosen.append(cid)
                elif cid in chosen:
                    chosen.remove(cid)
            return toggle

        for c in cards:
            d.add(fields.check("%s (%d)" % (c.name, c.cost), "pick-" + c.id, c.id in chosen, toggler(c.id)))

        def use(e):
            if len(chosen) != Deck.SIZE:
                ui.toast("Pick exactly %d cards; %d are picked" % (Deck.SIZE, len(chosen)))
                return
            d.dispose()
            if player:
                m.playerDeck = list(chosen)
            else:
                m.enemyDeck = list(chosen)
            self.show()

        d.add(ui.wood("Use these", "deckUse", use))
        d.add(ui.stone("Cancel", "deckCancel", lambda e: d.dispose()))
        d.show()


def _line(title, detail, name, remove):
    c = Container(BorderLayout())
    c.setUIID("ForgeRow")
    c.add(BorderLayout.CENTER, BoxLayout.encloseY(ui.label(title, "ForgeLabel"), ui.text(detail, "ForgeHelp")))
    c.add(BorderLayout.EAST, ui.button("x", "ForgeStep", name + "-remove", lambda e: remove()))
    return c
