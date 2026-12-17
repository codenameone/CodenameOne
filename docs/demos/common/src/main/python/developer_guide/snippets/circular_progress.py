# Python twin of circular-progress.
from java.com.codename1.components import CircularProgress
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::circular-progress[]
    form = Form("Upload", BoxLayout.y())
    upload = CircularProgress(0)
    upload.setRingSize(16, 2)
    form.add(upload)
    form.show()
    # as the work advances
    upload.setProgress(65)
    # or a label of your own instead of the percentage
    upload.setText("3 of 5")
    # end::circular-progress[]
