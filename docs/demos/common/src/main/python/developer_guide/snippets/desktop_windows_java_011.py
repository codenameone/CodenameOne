# Python twin of desktop-windows-java-011 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Desktop


def snippet(refreshWindowPlacement):
    # tag::desktop-windows-java-011[]
    # a monitor was added or removed, or one changed resolution
    Desktop.getInstance().addMonitorListener(lambda evt: refreshWindowPlacement())
    # end::desktop-windows-java-011[]
