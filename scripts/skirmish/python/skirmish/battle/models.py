"""The 3D look of every card: which model plays it, how big it stands, which
clip is its attack and whether it flies.

This table is the one place to re-skin a unit. The models are KayKit
characters and buildings by Kay Lousberg (CC0), packed into
``src/main/resources/model_*.glb`` by ``tools/pack-models.py``; drop in any
other skinned glTF with an ``Idle``, ``Running_A``, ``Death_A`` and an attack
clip and name it here."""
from java.com.codename1.gpu import GltfLoader
from java.com.codename1.io import Log
from java.com.codename1.ui import CN
from java.com.codenameone.examples.skirmish.rules import CardDef
from java.com.codenameone.examples.skirmish.rules.forge import GlbInspector
from java.java.io import IOException

from skirmish.battle import forgefiles
from skirmish.util import i32

WHITE = i32(0xffffffff)


class Look:
    """How one card looks on the field."""

    def __init__(self, model, size, attack, hover, tint, idle="Idle", run="Running_A", death="Death_A"):
        self.model = model
        # Height in tiles for a character; footprint width in tiles for a
        # building.
        self.size = size
        self.attack = attack
        self.hover = hover
        self.tint = tint
        self.idle = idle
        self.run = run
        self.death = death


_LOOKS = {}
_SCENES = {}


def _look(card, model, size, attack, hover, tint):
    _LOOKS[card] = Look(model, size, attack, hover, i32(tint))


_look("squire", "knight", 1.96, "1H_Melee_Attack_Chop", 0.0, 0xffffffff)
_look("twin-archers", "rogue_hooded", 1.67, "1H_Ranged_Shoot", 0.0, 0xffffffff)
_look("ogre", "barbarian", 3.04, "2H_Melee_Attack_Chop", 0.0, 0xffffffff)
_look("bat-swarm", "skeleton_rogue", 1.16, "1H_Melee_Attack_Chop", 1.6, 0xffb8c8ff)
_look("sharpshooter", "rogue", 1.89, "2H_Ranged_Shoot", 0.0, 0xffffffff)
_look("spearmen", "skeleton_warrior", 1.74, "1H_Melee_Attack_Chop", 0.0, 0xffffffff)
_look("drake", "mage", 2.03, "Spellcast_Shoot", 1.8, 0xffffffff)
_look("imp", "skeleton_minion", 1.38, "Unarmed_Melee_Attack_Punch_A", 0.0, 0xffffffff)
_look("imp-den", "crypt", 3.77, None, 0.0, 0xffffffff)


def of(card):
    """The look of ``card`` -- an id, or a ``CardDef`` from a Forge pack --
    or None for a spell or a tower (drawn by the view).

    A pack's card has its own model, bundled or uploaded, its size and tint,
    and the clips its author mapped. A card with no model of its own falls
    back to a bundled one by kind."""
    if isinstance(card, str):
        return _LOOKS.get(card)
    builtin = _LOOKS.get(card.id)
    if builtin is not None or card.kind == CardDef.SPELL or card.kind == CardDef.TOWER:
        return builtin
    model = card.model()
    if not model:
        model = "crypt" if card.kind == CardDef.BUILDING else "skeleton_rogue" if card.isFlying() else "knight"
    size = (3.5 if card.kind == CardDef.BUILDING else 1.9) * max(25, card.scalePercent()) / 100.0
    tint = WHITE if card.tint() < 0 else i32(0xff000000 | card.tint())
    clips = card.clips()
    attack = GlbInspector.clip(clips, "attack")
    if attack is None and card.kind != CardDef.BUILDING:
        attack = "1H_Ranged_Shoot" if card.range() > 1500 else "1H_Melee_Attack_Chop"
    return Look(model, size, attack, 1.6 if card.isFlying() else 0.0, tint,
                GlbInspector.clip(clips, "idle") or "Idle", GlbInspector.clip(clips, "run") or "Running_A",
                GlbInspector.clip(clips, "death") or "Death_A")


def isBundled(name):
    """Whether ``name`` is one of the models that ship with the game."""
    return CN.getResourceAsStream("/model_" + name + ".glb") is not None


def scene(name):
    """The parsed model ``name``, loaded once: ``/model_<name>.glb`` for a
    bundled one, or an uploaded file, ``asset:<sha256>``, from
    ``forgefiles``."""
    s = _SCENES.get(name)
    if s is None:
        stream = forgefiles.open_(name[6:]) if name.startswith("asset:") \
            else CN.getResourceAsStream("/model_" + name + ".glb")
        if stream is None:
            raise RuntimeError("missing model " + name)
        try:
            s = GltfLoader.loadScene(stream)
        except IOException as err:
            Log.e(err)
            raise RuntimeError("unreadable model " + name)
        _SCENES[name] = s
    return s
