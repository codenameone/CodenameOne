# Python twin of vision-text-live.
from java.com.codename1.ai.vision import TextRecognizer, VisionCameraView, VisionPipelineListener
from java.com.codename1.io import Log


# tag::vision-text-live[]
class _TextListener(VisionPipelineListener):
    def __init__(self, accept):
        self.accept = accept

    def result(self, text, source):
        for block in text.getBlocks():
            # Every frame is analyzed until one block looks like the
            # value being hunted for.
            value = str(block.getText())
            if value.startswith("SN-"):
                self.accept(value)
                return

    def error(self, error):
        Log.e(error)


def snippet(accept):
    view = VisionCameraView(TextRecognizer())
    view.setListener(_TextListener(accept))
# end::vision-text-live[]
