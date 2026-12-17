# Python twin of game-builder-java-003.
from java.com.codename1.gaming.level import AssetCatalog
from java.com.codename1.ui import CN
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form, Level1):
    # tag::game-builder-java-003[]
    game = form
    # The generated scene takes the catalog as a constructor argument, and
    # neither the scaffold nor the build produces one: it is yours to supply.
    # Bundle the pack JSON your level references as an app resource and load
    # it here. StarterPacks, which the editor uses, ships with the editor and
    # is not on an application's classpath.
    catalog = AssetCatalog.load(CN.getResourceAsStream("/my-packs.json"))

    # load() only parses the definitions. Nothing else loads the images,
    # sprite sheets and meshes they name, so without this the scene renders
    # placeholders and the sheets never animate.
    catalog.resolveArt()
    scene = Level1(catalog)  # the generated scene class
    game.add(BorderLayout.CENTER, scene)
    game.show()
    scene.start()
    # end::game-builder-java-003[]
