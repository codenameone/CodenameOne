# Python twin of createSeparator (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label


def snippet():
    # tag::createSeparator[]
    def createSeparator():
        sep = Label()
        sep.setUIID("Separator")
        # the separator line  is implemented in the theme using padding and background color, by default labels
        # are hidden when they have no content, this method disables that behavior
        sep.setShowEvenIfBlank(True)
        return sep
    # end::createSeparator[]
