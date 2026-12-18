# Python twin of expandable-text.
from java.com.codename1.components import ExpandableText
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::expandable-text[]
    form = Form("Review", BoxLayout.y())
    review = ("The battery lasts a full day of heavy use, the screen is bright "
              + "enough to read outdoors and the camera is quick to focus, even in low light.")
    text = ExpandableText(review, 3)
    text.setLinkText("More", "Less")
    form.add(text)
    form.show()
    # end::expandable-text[]
