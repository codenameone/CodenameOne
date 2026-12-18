# Python twin of platformer-import (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import LevelData, TiledImport
from java.com.codename1.gaming.platformer.view import SheetImport
from java.com.codename1.io import Util
from java.com.codename1.ui import Display, Image


def snippet():
    # tag::platformer-import[]
    d = Display.getInstance()
    sheetImage = Image.createImage(d.getResourceAsStream(None, "/hero.png"))
    sheetJson = Util.readToString(d.getResourceAsStream(None, "/hero.json"))
    hero = SheetImport.read(sheetImage, sheetJson)
    # A PlatformArt answers sheet(actor) with hero.getSheet()
    # and animator(actor) with hero.getAnimator().

    tmj = Util.readToString(d.getResourceAsStream(None, "/map.tmj"))
    level = LevelData.parse(TiledImport.toLevelJson(tmj))
    # end::platformer-import[]
