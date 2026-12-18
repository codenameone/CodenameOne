# Python twin of performance-java-017 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Util
from java.java.lang import System


def snippet(scrollY, contactsDemo, lastScroll):
    # tag::performance-java-017[]
    # don't do anything while we are scrolling or animating
    idle = System.currentTimeMillis() - lastScroll
    while (idle < 1500 or contactsDemo.getAnimationManager().isAnimating()
           or scrollY != contactsDemo.getScrollY()):
        scrollY = contactsDemo.getScrollY()
        Util.sleep(min(1500, max(100, 2000 - int(idle))))
        idle = System.currentTimeMillis() - lastScroll
    # end::performance-java-017[]
