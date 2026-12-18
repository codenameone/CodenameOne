"""The card editor: a troop, building, spell or tower of a pack's own, its
numbers and its looks, with a live preview of the model."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.ui import CN
from java.com.codename1.util import Base64
from java.com.codenameone.examples.skirmish.api import AssetUploadDto
from java.com.codenameone.examples.skirmish.rules import CardDef, TargetKind
from java.com.codenameone.examples.skirmish.rules.forge import AssetRef, GlbInspector, PackCodec, Validator
from java.java.lang import Long

from skirmish.battle import forgefiles, models
from skirmish.battle.modelpreview import ModelPreview
from skirmish.forge import fields, packeditor
from skirmish.net import api
from skirmish.ui import ui

# The characters that ship with the game.
BUNDLED = ["knight", "barbarian", "mage", "rogue", "rogue_hooded", "skeleton_warrior", "skeleton_minion",
           "skeleton_rogue", "crypt"]
_KINDS = ["Troop", "Building", "Spell", "Tower"]
_KIND_VALUES = [CardDef.TROOP, CardDef.BUILDING, CardDef.SPELL, CardDef.TOWER]
_TARGETS = ["Ground", "Ground and air", "Buildings only"]
_TARGET_VALUES = [TargetKind.GROUND, TargetKind.GROUND_AND_AIR, TargetKind.BUILDINGS]
_PARTS = ["idle", "run", "attack", "death"]
_PART_TITLES = ["Standing", "Walking", "Attacking", "Dying"]
_TINTS = [-1, 0xff8080, 0x80ff80, 0x8090ff, 0xffd060, 0x606070]


def create():
    cid = "my-card"
    cardSet = packeditor.pack.cardSet()
    n = 2
    while cardSet.get(cid) is not None:
        cid = "my-card-%d" % n
        n += 1
    c = (CardDef(cid, "My card", CardDef.TROOP, 3).hp(800).damage(120).hitTicks(24).range(800)
         .speed(45).radius(500).model("knight"))
    packeditor.pack.cards.add(c)
    _Editor(packeditor.pack.cards.size() - 1).show()


def edit(index):
    _Editor(index).show()


def _targetIndex(targets):
    for i in range(len(_TARGET_VALUES)):
        if _TARGET_VALUES[i] == targets:
            return i
    return 0


def _tintIndex(tint):
    for i in range(len(_TINTS)):
        if _TINTS[i] == tint:
            return i
    return 0


def _animations(sha):
    """The clips of a downloaded model, read from the file itself."""
    b = forgefiles.bytes_(sha)
    return [] if b is None else list(GlbInspector.inspect(b).animations)


def guessClips(clips):
    """"Idle", "Walk", "Attack_1", "Die" -- most rigs name their clips close
    enough to match without asking."""
    hints = [["idle", "stand"], ["run", "walk"], ["attack", "hit", "shoot", "punch", "slash"],
             ["death", "die", "dead"]]
    out = []
    for i in range(len(_PARTS)):
        found = None
        for clip in clips:
            lower = _asciiLower(clip)
            for h in hints[i]:
                if h in lower:
                    found = clip
                    break
            if found is not None:
                break
        if found is None and len(clips) > 0:
            found = clips[0]
        if found is not None:
            out.append(_PARTS[i] + "=" + found)
    return ";".join(out)


def _asciiLower(s):
    """Clip names are compared without the device's language: lower() would
    fold a Turkish dotted I differently."""
    return "".join(chr(ord(c) + 32) if "A" <= c <= "Z" else c for c in s)


class _Editor:
    def __init__(self, index):
        self._index = index
        self._card = PackCodec.card(packeditor.pack.cards.get(index))

    def _num(self, key):
        v = self._card.get(key)
        return int(v) if isinstance(v, int) and not isinstance(v, bool) else 0

    def _str(self, key):
        v = self._card.get(key)
        return v if isinstance(v, str) else None

    def _putInt(self, key, value):
        self._card.put(key, Long.valueOf(value))
        self._commit()

    def _put(self, key, value):
        self._card.put(key, value)
        self._commit()

    def _commit(self):
        """Writes the edited card back into the pack."""
        try:
            packeditor.pack.cards.set(self._index, PackCodec.readCard(PackCodec.Reader(self._card, "card")))
        except ValueError as e:
            ui.toast(str(e))

    def _clipOr(self, part, fallback):
        c = GlbInspector.clip(self._str("clips"), part)
        return fallback if c is None else c

    def show(self):
        f = ui.form("Card", "cardEditor")
        ui.back(f, packeditor.show)
        model = self._str("model")
        tint = 0xffffffff if self._num("tint") < 0 else 0xff000000 | self._num("tint")
        if model is not None and (models.isBundled(model)
                                  or (model.startswith("asset:") and forgefiles.has(model[6:]))):
            preview = ModelPreview(model, tint, self._clipOr("idle", "Idle"))
            preview.setName("cardPreview")
            f.add(ui.centered(preview))
            f.add(ui.row(
                ui.stone("Walk", "previewWalk", lambda e: preview.play(self._clipOr("run", "Running_A"))),
                ui.stone("Attack", "previewAttack",
                         lambda e: preview.play(self._clipOr("attack", "1H_Melee_Attack_Chop"))),
                ui.stone("Idle", "previewIdle", lambda e: preview.play(self._clipOr("idle", "Idle")))))
            f.addShowListener(lambda e: preview.start())
        num = self._num
        putInt = self._putInt
        f.add(fields.text("Name", "cardName", self._str("name"), 40, lambda v: self._put("name", v)))
        f.add(fields.area("Description", "cardDescription", self._str("description"), Validator.MAX_TEXT,
                          lambda v: self._put("description", v)))
        kind = num("kind")

        def setKind(v):
            putInt("kind", _KIND_VALUES[v])
            self.show()

        f.add(fields.choice("Kind", "cardKind", _KINDS, kind, setKind))
        f.add(fields.stepper("Elixir", "cardCost", num("cost"), 0 if kind == CardDef.TOWER else 1, 10, 1, "",
                             lambda v: putInt("cost", v)))
        if kind != CardDef.SPELL:
            f.add(fields.stepper("Hit points", "cardHp", num("hp"), 50, 8000, 50, "", lambda v: putInt("hp", v)))
            f.add(fields.tenths("Size", "cardRadius", num("radius") // 100, 2, 30, 1, " tiles",
                                lambda v: putInt("radius", v * 100)))
        f.add(fields.stepper("Damage", "cardDamage", num("damage"), 0, 2000, 10, "",
                             lambda v: putInt("damage", v)))
        if kind != CardDef.SPELL:
            f.add(fields.stepper("Attack every", "cardHitTicks", num("hitTicks"), 5, 200, 1, " ticks",
                                 lambda v: putInt("hitTicks", v)))
            f.add(fields.help("A battle runs 20 ticks a second."))
            f.add(fields.tenths("Range", "cardRange", num("range") // 100, 0, 120, 1, " tiles",
                                lambda v: putInt("range", v * 100)))
            f.add(fields.choice("Attacks", "cardTargets", _TARGETS, _targetIndex(num("targets")),
                                lambda v: putInt("targets", _TARGET_VALUES[v])))
        if kind == CardDef.TROOP:
            f.add(fields.stepper("Speed", "cardSpeed", num("speed"), 0, 150, 5, "", lambda v: putInt("speed", v)))
            f.add(fields.stepper("How many", "cardCount", max(1, num("count")), 1, 12, 1, "",
                                 lambda v: putInt("count", v)))
            f.add(fields.check("Flies", "cardFlying", self._card.get("flying") is True,
                               lambda v: self._put("flying", bool(v))))
        f.add(fields.tenths("Splash", "cardSplash", num("splash") // 100, 0, 60, 5, " tiles",
                            lambda v: putInt("splash", v * 100)))
        if kind == CardDef.BUILDING:
            f.add(fields.stepper("Lasts", "cardLifetime", num("lifetimeTicks") // 20, 0, 300, 5, " s",
                                 lambda v: putInt("lifetimeTicks", v * 20)))
        if kind == CardDef.TROOP or kind == CardDef.BUILDING:
            self._looks(f, model)

        def delete(e):
            packeditor.pack.cards.remove(self._index)
            packeditor.show()

        f.add(ui.row(ui.stone("Done", "cardDone", lambda e: packeditor.show()),
                     ui.stone("Delete card", "cardDelete", delete)))
        f.show()

    def _looks(self, f, model):
        f.add(ui.label("Looks", "SectionTitle"))
        uploaded = model is not None and model.startswith("asset:")
        options = list(BUNDLED) + (["Your model"] if uploaded else [])

        def setModel(v):
            if v < len(BUNDLED):
                self._put("model", BUNDLED[v])
                self._put("clips", None)
                self.show()

        f.add(fields.choice("Character", "cardModel", options,
                            len(BUNDLED) if uploaded else fields.indexOf(BUNDLED, model), setModel))
        f.add(ui.stone("Import a glTF model (.glb)", "cardImport", lambda e: self._importModel()))
        f.add(fields.help("A rigged, animated .glb up to %d MB. A moderator looks at every uploaded model before "
                          "others see it in a listed pack." % (Validator.MAX_MODEL_BYTES // (1024 * 1024))))
        f.add(fields.stepper("Scale", "cardScale", max(25, self._num("scalePercent")), 25, 400, 5, "%",
                             lambda v: self._putInt("scalePercent", v)))

        def setTint(v):
            self._putInt("tint", _TINTS[v])
            self.show()

        f.add(fields.choice("Tint", "cardTint", ["None", "Red", "Green", "Blue", "Gold", "Shadow"],
                            _tintIndex(self._num("tint")), setTint))
        if uploaded:
            a = packeditor.pack.asset(model[6:])
            clips = [] if a is None else _animations(model[6:])
            if len(clips) > 0:
                for i in range(len(_PARTS)):
                    part = _PARTS[i]
                    now = GlbInspector.clip(self._str("clips"), part)
                    f.add(fields.choice(_PART_TITLES[i], "clip-" + part, clips, fields.indexOf(clips, now),
                                        (lambda p: lambda v: self._setClip(p, clips[v]))(part)))

    def _setClip(self, part, clip):
        out = []
        for p in _PARTS:
            v = clip if p == part else GlbInspector.clip(self._str("clips"), p)
            if v is not None:
                out.append(p + "=" + v)
        self._put("clips", ";".join(out))

    def _importModel(self):
        """Picks a .glb, checks it here with the same inspector the server
        uses, uploads it, and makes it this card's model with its clips
        matched by name where the names make it obvious."""
        def chosen(e):
            src = None if e is None else e.getSource()
            if not isinstance(src, str):
                return
            try:
                stream = FileSystemStorage.getInstance().openInputStream(src)
                try:
                    data = Util.readInputStream(stream)
                finally:
                    stream.close()
            except Exception:
                ui.failed(0, "That file could not be read")
                return
            report = GlbInspector.inspect(data)
            if not report.ok():
                ui.failed(0, "That model cannot be used: " + report.problem)
                return
            name = src[max(src.rfind("/"), src.rfind("\\")) + 1:]

            def uploaded(asset):
                def keep():
                    forgefiles.put(asset.sha256(), data)
                    if packeditor.pack.asset(asset.sha256()) is None:
                        r = AssetRef()
                        r.sha256 = asset.sha256()
                        r.kind = AssetRef.MODEL
                        r.name = name[:60]
                        r.bytes = len(data)
                        packeditor.pack.assets.add(r)
                    self._card.put("model", "asset:" + asset.sha256())
                    self._card.put("clips", guessClips(list(report.animations)))
                    self._commit()
                    self.show()
                ui.later(keep)

            api.forge().upload(AssetUploadDto(name, AssetRef.MODEL, Base64.encodeNoNewline(data)),
                               Net.to(uploaded, ui.failed))

        CN.openFileChooser(chosen, ".glb")
