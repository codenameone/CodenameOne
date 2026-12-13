# Python twin of miscellaneous-features-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.messaging import Message
from java.com.codename1.ui import Display


def snippet():
    # tag::miscellaneous-features-java-005[]
    m = Message("Body of message")
    Display.getInstance().sendMessage(["someone@gmail.com"], "Subject of message", m)
    # end::miscellaneous-features-java-005[]
