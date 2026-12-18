# Python twin of platformer-first-level (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import LevelData
from java.com.codename1.gaming.platformer.view import PlatformView, ProceduralArt
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::platformer-first-level[]
    json = ("{\"name\":\"First steps\",\"tileSize\":16,"
            + "\"tiles\":["
            + "\"#..............#\","
            + "\"#.........====.#\","
            + "\"#.....H........#\","
            + "\"#.....H..../####\","
            + "\"################\"],"
            + "\"spawn\":[1,3],\"goal\":[14,2,1,1],"
            + "\"abilities\":[\"move\",\"ladder\",\"jump\",\"dash\"]}")
    level = LevelData.parse(json)
    world = level.createWorld(42)

    form = Form("First steps", BorderLayout())
    view = PlatformView(world, ProceduralArt(level.getTileSize()))
    view.setVisibleRows(12)
    form.add(BorderLayout.CENTER, view)
    form.show()
    view.start()
    # end::platformer-first-level[]
