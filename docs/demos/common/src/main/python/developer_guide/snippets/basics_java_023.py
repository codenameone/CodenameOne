# Python twin of basics-java-023.
from java.com.codename1.ui import Label


def snippet(tl, hi):
    # tag::basics-java-023[]
    cn = tl.createConstraint()
    cn.setWidthPercentage(20)
    hi.add(cn, Label("AAA"))
    # end::basics-java-023[]
