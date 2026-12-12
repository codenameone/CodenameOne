# Python twin of image-cropper.
from java.com.codename1.components import ImageViewer
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, Image


def snippet():
    # tag::image-cropper[]
    cropper = ImageViewer(Image.createImage(600, 400, 0xff336699))
    cropper.setCropMode(True)
    cropper.setCropAspectRatio(1.0)
    cropper.setCropCircle(True)
    done = Button("Use photo")

    def usePhoto(e):
        avatar = cropper.getCroppedImage()
        Log.p("Cropped to " + str(avatar.getWidth()) + "x" + str(avatar.getHeight()))

    done.addActionListener(usePhoto)
    # end::image-cropper[]
