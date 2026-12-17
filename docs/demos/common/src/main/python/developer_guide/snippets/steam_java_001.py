# Python twin of steam-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import Gamepad, Gamepads
from java.com.codename1.io import Log


def readPad():
    # tag::steam-java-001[]
    pad = Gamepads.getGamepad(0)
    if pad is not None and pad.isConnected():
        x = pad.getAxis(Gamepad.AXIS_LEFT_X)  # -1..1, dead zone applied
        jump = pad.isButtonDown(Gamepad.BUTTON_A)
        Log.p("stick " + str(x) + ", jump " + str(jump))
    # end::steam-java-001[]
