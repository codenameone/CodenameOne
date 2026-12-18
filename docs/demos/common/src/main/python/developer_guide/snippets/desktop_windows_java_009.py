# Python twin of desktop-windows-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Desktop


def snippet(pointerX, pointerY):
    # tag::desktop-windows-java-009[]
    for m in Desktop.getInstance().getMonitors():
        print(m.getName()
                + " bounds=" + str(m.getBounds())
                + " workArea=" + str(m.getWorkArea())
                + " scale=" + str(m.getScale())
                + " dpi=" + str(m.getDotsPerInch())
                + (" (primary)" if m.isPrimary() else ""))

    under = Desktop.getInstance().getMonitorAt(pointerX, pointerY)
    whole = Desktop.getInstance().getDesktopBounds()   # union of every monitor
    # end::desktop-windows-java-009[]
