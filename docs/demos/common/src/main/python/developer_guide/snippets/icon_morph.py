# Python twin of icon-morph.
from java.com.codename1.components import IconMorph
from java.com.codename1.io import Log
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import FlowLayout


def snippet():
    # tag::icon-morph[]
    form = Form("Player", FlowLayout())
    play = IconMorph(FontImage.MATERIAL_PLAY_ARROW, FontImage.MATERIAL_PAUSE)
    play.addActionListener(lambda e: Log.p("Playing" if play.isMorphed() else "Paused"))
    menu = IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK)
    menu.setRotation(180)
    form.add(play).add(menu)
    form.show()
    # end::icon-morph[]
