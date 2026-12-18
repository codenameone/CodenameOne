# Python twin of firebase-storage.
from java.com.codename1.cloud.firebase import FirebaseAuthTokenProvider, FirebaseStorage
from java.com.codename1.io import Log


def snippet():
    # tag::firebase-storage[]
    photo = b""  # the JPEG bytes from the camera or gallery
    storage = FirebaseStorage("my-project.appspot.com")
    storage.setTokenProvider(FirebaseAuthTokenProvider())
    storage.uploadResumable("photos/beach.jpg", photo, "image/jpeg",
                            lambda sent, total: Log.p("Uploaded " + str(sent * 100 // total) + "%"))

    storage.getDownloadUrl("photos/beach.jpg").ready(
        lambda url: Log.p("Share " + str(url)))
    # end::firebase-storage[]
