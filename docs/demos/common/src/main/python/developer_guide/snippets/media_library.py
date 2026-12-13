# Python twin of media-library (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.media import MediaLibrary


def snippet():
    # tag::media-library[]
    photo = FileSystemStorage.getInstance().getAppHomePath() + "receipt.jpg"

    def on_saved(saved):
        Log.p("Saved to Photos" if saved else "Could not save")
    MediaLibrary.saveImage(photo, "Receipts", on_saved)
    # end::media-library[]
