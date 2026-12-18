# Python twin of vision-camera-view.
from java.com.codename1.ai.vision import FaceDetector, VisionCameraView, VisionPipelineListener
from java.com.codename1.camera import CameraFacing
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


# tag::vision-camera-view[]
class SelfieListener(VisionPipelineListener):
    def __init__(self, shutter, status_label):
        self.shutter = shutter
        self.status_label = status_label

    def result(self, faces, source):
        self.shutter.setEnabled(len(faces) == 1)
        self.status_label.setText("Looking good" if len(faces) == 1
                                  else "Fit exactly one face in the frame")

    def error(self, error):
        Log.e(error)


def snippet(shutter, status_label):
    view = VisionCameraView(FaceDetector())
    view.setFacing(CameraFacing.FRONT)
    view.setListener(SelfieListener(shutter, status_label))

    form = Form("Selfie", BorderLayout())
    form.add(BorderLayout.CENTER, view)
    form.add(BorderLayout.SOUTH, BoxLayout.encloseY(status_label, shutter))
    form.show()
    # The camera is opened when the form is shown and released when the
    # user navigates away. Call view.close() when the screen is finished
    # with for good, which also releases the detector.
# end::vision-camera-view[]
