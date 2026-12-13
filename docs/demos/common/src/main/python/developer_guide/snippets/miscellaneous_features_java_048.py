# Python twin of miscellaneous-features-java-048 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import Capture
from java.com.codename1.io import FileSystemStorage, Storage, Util


def snippet(myImageFileName):
    # tag::miscellaneous-features-java-048[]
    filePath = Capture.capturePhoto()
    if filePath is not None:
        Util.copy(FileSystemStorage.getInstance().openInputStream(filePath), Storage.getInstance().createOutputStream(myImageFileName))
    # end::miscellaneous-features-java-048[]
