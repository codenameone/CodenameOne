# Python twin of io-java-177.
from java.com.codename1.components import ScaleImageLabel
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.io.filechooser import FileDialogOption, FileTypeFilter, OpenFileRequest
from java.com.codename1.ui import Display, Image, Label


def snippet():
    # tag::io-java-177[]
    def previewPhoto(path):
        try:
            with FileSystemStorage.getInstance().openInputStream(path) as stream:
                return ScaleImageLabel(Image.createImage(stream))
        except Exception as err:
            return Label("No preview")

    def onPicked(result):
        if result.isCancelled():
            return
        strip = "true" == result.getOptionValue("strip")
        for path in result.getPaths():
            # import each file, honouring strip
            pass

    Display.getInstance().showOpenDialog(OpenFileRequest()
            .title("Import photos")
            .multiSelect(True)
            .addFilter(FileTypeFilter("Images")
                    .extensions("png", "jpg").mimeTypes("image/*"))
            .addOption(FileDialogOption.checkbox("strip", "Remove location data", True))
            .preview(previewPhoto),
        onPicked)
    # end::io-java-177[]
