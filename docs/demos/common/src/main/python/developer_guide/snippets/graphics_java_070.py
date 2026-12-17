# Python twin of graphics-java-070 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import URLImage


# tag::graphics-java-070[]
class _Adapter(URLImage.ImageAdapter):
    def adaptImage(self, downloadedImage, placeholderImage):
        # Called once the download has finished: return the image to show.
        if downloadedImage is None:
            return placeholderImage
        return downloadedImage
# end::graphics-java-070[]
