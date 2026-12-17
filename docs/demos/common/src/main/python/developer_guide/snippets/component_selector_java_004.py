# Python twin of component-selector-java-004 (scripts/developer-guide/guide_languages.rb).


def snippet(evenComponents):
    # tag::component-selector-java-004[]
    for c in evenComponents:
        c.getStyle().setBgColor(0xcccccc)
    # end::component-selector-java-004[]
