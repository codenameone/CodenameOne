# Python twin of game-development-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import AnimatedSprite


def snippet(getScene, runFrames, moving, facing):
    # tag::game-development-java-003[]
    hero = AnimatedSprite(runFrames, 0.09)   # Image[6], 90ms each
    hero.play()
    getScene().add(hero)

    # in update(double dt):
    if moving:
        hero.play()
        hero.setScale(facing, 1.0)     # facing is -1 (left) or 1 (right)
    else:
        hero.pause()
        hero.setCurrentFrame(0)      # standing pose
    # end::game-development-java-003[]
