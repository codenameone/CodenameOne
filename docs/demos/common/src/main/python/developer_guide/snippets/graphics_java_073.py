# Python twin of graphics-java-073.
from java.com.codename1.ui import EncodedImage, Image, URLImage


def snippet(placeholder: EncodedImage):
    # tag::graphics-java-073[]
    roundMask = Image.createImage(placeholder.getWidth(), placeholder.getHeight(), 0xff000000)
    gr = roundMask.getGraphics()
    gr.setColor(0xffffff)
    gr.fillArc(0, 0, placeholder.getWidth(), placeholder.getHeight(), 0, 360)

    ada = URLImage.createMaskAdapter(roundMask)
    i = URLImage.createToStorage(placeholder, "fileNameInStorage", "https://xxx/myurl.jpg", ada)
    # end::graphics-java-073[]
