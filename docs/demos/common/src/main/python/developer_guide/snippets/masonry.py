# Python twin of masonry.
from java.com.codename1.components import ScaleImageLabel
from java.com.codename1.ui import Container, Form, Image
from java.com.codename1.ui.layouts import BorderLayout, MasonryLayout


def snippet():
    # tag::masonry[]
    form = Form("Gallery", BorderLayout())
    feed = Container(MasonryLayout(2))
    feed.setScrollableY(True)
    heights = [240, 160, 300, 200, 180, 260]
    for h in heights:
        # stands in for a downloaded photo
        photo = Image.createImage(200, h, 0xff90caf9)
        feed.add(ScaleImageLabel(photo))
    form.add(BorderLayout.CENTER, feed)
    form.show()
    # end::masonry[]
