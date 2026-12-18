# Python twin of vision-pose.
from java.com.codename1.ai.vision import PoseDetector, PoseLandmarks, VisionCameraView, VisionPipelineListener
from java.com.codename1.io import Log


# tag::vision-pose[]
class _RepListener(VisionPipelineListener):
    def __init__(self, status_label):
        self.status_label = status_label
        self.was_up = False
        self.reps = 0

    def result(self, pose, source):
        wrist = pose.getLandmark(PoseLandmarks.RIGHT_WRIST)
        shoulder = pose.getLandmark(PoseLandmarks.RIGHT_SHOULDER)
        if wrist is None or shoulder is None or wrist.getConfidence() < 0.6:
            return  # this frame did not see the arm
        # Y grows downwards, so "above" is the smaller value.
        up = wrist.getPosition().getY() < shoulder.getPosition().getY()
        if up and not self.was_up:
            self.reps += 1
            self.status_label.setText(str(self.reps))
        self.was_up = up

    def error(self, error):
        Log.e(error)


def snippet(status_label):
    view = VisionCameraView(PoseDetector())
    view.setListener(_RepListener(status_label))
# end::vision-pose[]
