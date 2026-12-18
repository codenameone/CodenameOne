# Python twin of component-selector-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import ComponentSelector


def snippet(table):
    # tag::component-selector-java-003[]
    ComponentSelector.select(".even", table).setBgColor(0xcccccc).setBgTransparency(255)
    # end::component-selector-java-003[]
