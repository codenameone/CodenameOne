# Python twin of basics-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Component


def snippet(cmp1, cmp2, cmp3, cmp4, cmp5, cmp6, cmp7):
    # tag::basics-java-001[]
    Component.setSameWidth(cmp1, cmp2, cmp3, cmp4)
    Component.setSameHeight(cmp5, cmp6, cmp7)
    # end::basics-java-001[]
