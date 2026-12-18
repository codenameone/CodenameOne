# Python twin of performance-java-019 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import System


def snippet(contactsDemo, lastScroll):
    # tag::performance-java-019[]
    initial = -1

    def scrollChanged(scrollX, scrollY, oldscrollX, oldscrollY):
        nonlocal initial, lastScroll
        # scrolling is sensitive on devices...
        if initial < 0:
            initial = scrollY
        lastScroll = System.currentTimeMillis()
        # ...
    contactsDemo.addScrollListener(scrollChanged)
    # end::performance-java-019[]
