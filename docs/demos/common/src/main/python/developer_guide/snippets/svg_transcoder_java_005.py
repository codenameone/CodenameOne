# Python twin of svg-transcoder-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.util import Resources


def snippet():
    # tag::svg-transcoder-java-005[]
    light_switch = Resources.getGlobalResources().getImage("light_switch.riv")
    light_switch.setAnimationInput("isOn", True)
    light_switch.setAnimationInput("level", 3.0)
    light_switch.fireAnimationTrigger("bump")
    # end::svg-transcoder-java-005[]
