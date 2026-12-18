# Python twin of masonry-adaptive.
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import MasonryLayout


def snippet():
    # tag::masonry-adaptive[]
    layout = MasonryLayout(2)
    layout.setMinimumColumnWidth(40)
    layout.setGap(2)
    feed = Container(layout)
    # end::masonry-adaptive[]
