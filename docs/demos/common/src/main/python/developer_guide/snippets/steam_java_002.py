# Python twin of steam-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming import GameServices


def snippet():
    # tag::steam-java-002[]
    saveBytes = b"level=3"
    if GameServices.isAvailable():  # true on Steam
        GameServices.unlockAchievement("FIRST_WIN")
        GameServices.setStat("wins", GameServices.getStatInt("wins", 0) + 1)
        GameServices.commit()
        GameServices.writeSave("slot1", saveBytes)
    # end::steam-java-002[]
