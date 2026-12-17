from java.com.codename1.charts.util import ColorUtil
# Python twin of svg-transcoder-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.util import Resources


def snippet():
    # tag::svg-transcoder-java-006[]
    img = Resources.getGlobalResources().getImage("juice.riv")
    img.setAnimationProperty("profile/name", "Ada")
    img.setAnimationProperty("score", 42.0)
    img.setAnimationProperty("theme/accent", ColorUtil.argb(0xff, 0x33, 0x66, 0xcc))
    progress = img.getAnimationProperty("progress")
    # end::svg-transcoder-java-006[]
