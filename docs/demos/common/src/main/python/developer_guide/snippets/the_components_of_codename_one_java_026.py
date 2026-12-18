# Python twin of the-components-of-codename-one-java-026.
from java.com.codename1.ui import TextComponent


def snippet():
    # tag::the-components-of-codename-one-java-026[]
    t = (TextComponent()
         .text("This appears in the text field")
         .hint("This is the hint")
         .label("This is the label")
         .multiline(True))
    # end::the-components-of-codename-one-java-026[]
