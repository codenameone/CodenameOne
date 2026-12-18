# Python twin of game-assets-java-001 (Game-Assets.asciidoc).
from java.com.codename1.gaming.level import Material, MaterialRegistry


def snippet():
    # tag::game-assets-java-001[]
    MaterialRegistry.register(Material("lava", "Lava", 0xc0392b).setSolid(True))
    m = MaterialRegistry.get("lava")  # never null; unknown ids return gray
    # end::game-assets-java-001[]
