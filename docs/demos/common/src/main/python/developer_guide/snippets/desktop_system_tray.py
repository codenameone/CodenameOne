# Python twin of desktop-system-tray (Desktop-Integration.asciidoc).
from java.com.codename1.desktop import SystemTray
from java.com.codename1.io import Log
from java.com.codename1.ui import FontImage


def snippet():
    # tag::desktop-system-tray[]
    if SystemTray.isSupported():
        icon = FontImage.createMaterial(FontImage.MATERIAL_CLOUD, "Label", 4)
        SystemTray.show(icon, "Sync is running")

        def on_menu(evt):
            Log.p("Sync requested")

        SystemTray.addMenuItem("Sync now", on_menu)

        def on_click(evt):
            Log.p("Tray icon clicked")

        SystemTray.addClickListener(on_click)
    # end::desktop-system-tray[]
