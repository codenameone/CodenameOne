# Python twin of skeleton-shapes.
from java.com.codename1.components import Skeleton
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::skeleton-shapes[]
    form = Form("Loading", BoxLayout.y())
    header = BorderLayout.centerEastWest(Skeleton.text(2), None, Skeleton.circle(10))
    form.add(header)
    form.add(Skeleton.rect(0, 30))      # an image across the full width
    form.add(Skeleton.card())           # image, title and two lines
    form.add(Skeleton.rows(3).shimmer(False).uiid("MyPlaceholder"))
    form.show()
    # end::skeleton-shapes[]
