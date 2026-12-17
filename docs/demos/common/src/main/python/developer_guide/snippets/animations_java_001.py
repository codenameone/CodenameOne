# Python twin of animations-java-001.
from java.com.codename1.ui import Form
from java.com.codename1.ui.animations import MorphTransition


def snippet():
    # tag::animations-java-001[]
    nextForm = Form()
    morph = MorphTransition.create(300) \
        .snapshotMode(True) \
        .morph("card")
    nextForm.setTransitionInAnimator(morph)
    nextForm.show()
    # end::animations-java-001[]
