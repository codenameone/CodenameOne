# Python twin of graphics-java-072.
from java.com.codename1.ui import EncodedImage, URLImage


def snippet(placeholder: EncodedImage, userId: str, baseUrl: str):
    # tag::graphics-java-072[]
    profilePic = URLImage.createToStorage(
            placeholder,
            "profile-" + userId,
            baseUrl + "/users/" + userId + "/picture",
            URLImage.RESIZE_SCALE_TO_FILL,
            lambda req: req.addRequestHeader("X-API-Version", "2"))
    # end::graphics-java-072[]
