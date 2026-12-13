# Python twin of game-development-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import Sprite


def snippet(getCamera, getScene, treeImage):
    # tag::game-development-java-009[]
    (getCamera()
            .setPerspective(60, 0.1, 500.0)   # vertical FOV, near, far
            .setPosition(0, 6, 12)            # eye
            .setTarget(0, 0, 0))             # look-at

    tree = Sprite(treeImage)
    tree.setPosition(0, 1, 0)            # world coordinates, y up
    tree.setSize(2, 4)                   # size is now in world units, not pixels
    getScene().add(tree)
    # end::game-development-java-009[]
