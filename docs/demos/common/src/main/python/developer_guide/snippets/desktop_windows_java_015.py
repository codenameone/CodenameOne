# Python twin of desktop-windows-java-015 (scripts/developer-guide/guide_languages.rb).


def snippet(dialog, window, top, bottom, left, right):
    # tag::desktop-windows-java-015[]
    dialog.setTopLevelHost(window)
    dialog.show(top, bottom, left, right)
    # end::desktop-windows-java-015[]
