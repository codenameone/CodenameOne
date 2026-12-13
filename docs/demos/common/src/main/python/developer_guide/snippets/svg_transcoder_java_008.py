# Python twin of svg-transcoder-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.util import Resources


def snippet():
    # tag::svg-transcoder-java-008[]
    img = Resources.getGlobalResources().getImage("juice.riv")
    img.setAnimationPlaying(False)
    img.advanceAnimation(0.5)
    # end::svg-transcoder-java-008[]
