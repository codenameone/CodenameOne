# Python twin of basics-java-011.
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout


def snippet(cmp1, cmp2, cmp3, cmp4, cmp5, cmp6):
    # tag::basics-java-011[]
    boxY = BoxLayout.encloseY(cmp1, cmp2)  # <1>
    boxX = BoxLayout.encloseX(cmp3, cmp4)
    flowCenter = FlowLayout.encloseCenter(cmp5, cmp6)  # <2>
    # end::basics-java-011[]
