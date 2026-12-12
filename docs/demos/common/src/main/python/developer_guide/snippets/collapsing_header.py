# Python twin of collapsing-header.
from java.com.codename1.components import ScaleImageLabel, SpanLabel
from java.com.codename1.ui import Form, Image
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::collapsing-header[]
    cover = Image.createImage(1200, 600, 0xff3f6e8c)
    form = Form("Lisbon", BoxLayout.y())
    form.getToolbar().setCollapsingHeader(ScaleImageLabel(cover))
    form.add(SpanLabel("Seven hills, yellow trams and the best custard tarts."))
    form.show()
    # end::collapsing-header[]
