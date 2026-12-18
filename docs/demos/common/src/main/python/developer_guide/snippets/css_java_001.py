# Python twin of css-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label
from java.com.codename1.ui.util import Resources


def snippet():
    # tag::css-java-001[]
    theme = Resources.openLayered("/theme")

    bookmark = Label(theme.getImage("Bookmark-icon.png"))
    # end::css-java-001[]
    return bookmark
