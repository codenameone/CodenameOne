# Python twin of platformer-game-level (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Character
from java.java.util import HashMap
from java.com.codename1.gaming.platformer.view import GameLevelImport


def snippet(level, seed):
    # tag::platformer-game-level[]
    tiles = HashMap()
    tiles.put("grass", Character.valueOf('#'))
    tiles.put("plank", Character.valueOf('='))
    entities = HashMap()
    entities.put("start", "spawn")
    entities.put("coin", "coin")
    world = GameLevelImport.toLevelData(level, tiles, entities).createWorld(seed)
    # end::platformer-game-level[]
