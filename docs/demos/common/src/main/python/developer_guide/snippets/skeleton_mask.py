# Python twin of skeleton-mask.
from java.com.codename1.components import Skeleton, SpanLabel
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.animations import CommonTransitions
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.util import UITimer


def snippet():
    # tag::skeleton-mask[]
    form = Form("Profile", BoxLayout.y())
    bio = SpanLabel()
    form.add(Label("About")).add(bio)
    form.show()
    Skeleton.show(bio, Skeleton.text(3))

    # Stands in for loading the profile.
    def onLoaded():
        bio.setText("Builds mobile apps in Java and Kotlin, and drinks too much coffee.")
        Skeleton.hide(bio, CommonTransitions.createFade(200))

    UITimer.timer(2000, False, form, onLoaded)
    # end::skeleton-mask[]
