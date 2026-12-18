# Python twin of game-development-java-015 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import Sprite


def snippet(crate, crateImage, getScene, world, dt):
    # tag::game-development-java-015[]
    crateSprite = Sprite(crateImage)
    crate.setLinkedSprite(crateSprite)
    getScene().add(crateSprite)

    # in update(double dt):
    world.step(dt)   # moves crate, which moves crateSprite, which the scene draws
    # end::game-development-java-015[]
