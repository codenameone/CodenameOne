# Python twin of game-builder-java-001.
from java.com.codename1.gaming.level import AssetCatalog, GameLevel, GameSceneView
from java.com.codename1.ui import CN
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form, packs_json):
    # tag::game-builder-java-001[]
    # Flat resource namespace on the device -- "/Level1.game", not
    # "/games/Level1.game", which resolves to null there. This is the
    # path the editor's generated companion uses.
    level = GameLevel.load(CN.getResourceAsStream("/Level1.game"))
    # load() only parses the pack definitions. resolveArt() is what loads the
    # images, sheets and meshes they name, and the 2D constructor realizes
    # sprites immediately -- so resolve before constructing, or the scene is
    # built from placeholders and stays that way.
    catalog = AssetCatalog.load(packs_json)
    catalog.resolveArt()
    view = GameSceneView(level, catalog)
    form.add(BorderLayout.CENTER, view)
    form.show()
    view.start()
    # end::game-builder-java-001[]
