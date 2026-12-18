# Python twin of game-development-java-011 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import Model
from java.com.codename1.gpu import Material, Primitives


def snippet(device, makeGridImage, addModel, cubeMesh, brick):
    # tag::game-development-java-011[]
    ground = Primitives.quad(device, 64.0)
    grid = device.createTexture(makeGridImage())      # any Image you draw
    mat = (Material(Material.Type.LAMBERT)
            .setColor(0xff3f7d4f).setTexture(grid))
    floor = Model(ground, mat).setRotation(-90, 0, 0)  # lay the quad flat
    addModel(floor)

    # one cube mesh, scaled into buildings of varying height:
    tower = Model(cubeMesh, brick).setScale(1.5, 4.0, 1.5).setPosition(9, 2, 0)
    addModel(tower)
    # end::game-development-java-011[]
