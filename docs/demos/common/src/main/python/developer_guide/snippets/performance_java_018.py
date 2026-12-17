# Python twin of performance-java-018 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import System


def snippet(parentForm, lastScroll):
    # tag::performance-java-018[]
    def onDrag(e):
        nonlocal lastScroll
        lastScroll = System.currentTimeMillis()
    parentForm.addPointerDraggedListener(onDrag)
    # end::performance-java-018[]
