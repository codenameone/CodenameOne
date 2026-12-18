# Python twin of graphics-java-069.
from java.com.codename1.ui import EncodedImage, Image, URLImage


def snippet(placeholder: EncodedImage):
    # tag::graphics-java-069[]
    i = URLImage.createToStorage(placeholder, "fileNameInStorage", "https://xxx/myurl.jpg", URLImage.RESIZE_SCALE)
    # end::graphics-java-069[]
