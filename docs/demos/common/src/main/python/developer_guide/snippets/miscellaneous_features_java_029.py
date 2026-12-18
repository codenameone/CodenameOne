# Python twin of miscellaneous-features-java-029 (scripts/developer-guide/guide_languages.rb).


def snippet(myMultiButton):
    # tag::miscellaneous-features-java-029[]
    def onAction(e):
        if e.getComponent() is myMultiButton:
            # this won't occur since the source component is really a button!
            pass
        if e.getActualComponent() is myMultiButton:
            # this will happennull
            pass

    myMultiButton.addActionListener(onAction)
    # end::miscellaneous-features-java-029[]
