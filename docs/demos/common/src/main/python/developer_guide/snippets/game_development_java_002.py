# Python twin of game-development-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import TouchControls
from java.com.codename1.ui import Display


def snippet(getControls, getInput):
    # tag::game-development-java-002[]
    c = getControls()

    # analog stick, bottom-left, 80px radius, 24px in from the safe-area edges
    c.addJoystick(80, TouchControls.LEFT, TouchControls.BOTTOM, 24)

    # a JUMP button, bottom-right, mapped to GAME_FIRE
    jumpKey = Display.getInstance().getKeyCode(Display.GAME_FIRE)
    (c.addButton(jumpKey, 55, TouchControls.RIGHT, TouchControls.BOTTOM, 30)
            .setLabel("Jump").setColor(0xc0ff7043))

    # then read input exactly as you would for a keyboard:
    ax = getInput().getAxisX()                 # analog steering
    jump = getInput().wasKeyPressed(jumpKey)  # or GAME_UP, etc.
    # end::game-development-java-002[]
