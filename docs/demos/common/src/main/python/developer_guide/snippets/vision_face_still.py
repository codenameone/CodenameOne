# Python twin of vision-face-still (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import FaceDetector, VisionImage
from java.com.codename1.io import Log
from java.com.codename1.ui import EncodedImage


def snippet(jpegBytes, preview):
    # tag::vision-face-still[]
    photo = EncodedImage.create(jpegBytes)
    detector = FaceDetector()

    def onFaces(faces):
        if len(faces) > 0:
            box = faces[0].getBounds().toBounds(0, 0, photo.getWidth(), photo.getHeight())
            preview.setIcon(photo.subImage(box.getX(), box.getY(),
                                           box.getWidth(), box.getHeight(), True))
        detector.close()

    def onError(error):
        Log.e(error)
        detector.close()

    detector.process(VisionImage.fromImage(photo)).ready(onFaces).except_(onError)
    # end::vision-face-still[]
