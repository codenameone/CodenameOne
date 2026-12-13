# Python twin of desktop-windows-java-010 (scripts/developer-guide/guide_languages.rb).


def snippet(w):
    # tag::desktop-windows-java-010[]
    w.getMonitor()     # the Monitor this window currently sits on
    w.getScale()       # that monitor's backing scale, e.g. 1.0 or 2.0
    w.getDensity()     # that monitor's density bucket
    # end::desktop-windows-java-010[]
