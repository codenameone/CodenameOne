# Python twin of desktop-global-hotkey (Desktop-Integration.asciidoc).
from java.com.codename1.desktop import GlobalHotkeys
from java.com.codename1.io import Log


def snippet():
    # tag::desktop-global-hotkey[]
    if GlobalHotkeys.isSupported():
        def on_hotkey(evt):
            Log.p("Quick capture")

        id = GlobalHotkeys.register(ord("K"), GlobalHotkeys.MOD_CTRL | GlobalHotkeys.MOD_SHIFT, on_hotkey)
        Log.p("System wide: " + str(GlobalHotkeys.isGlobal()) + ", id " + str(id))
    # end::desktop-global-hotkey[]
