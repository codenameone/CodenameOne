# Python twin of graphics-java-071.
from java.com.codename1.io import Preferences
from java.com.codename1.ui import URLImage


def snippet(token: str):
    # tag::graphics-java-071[]
    # Global default for createToStorage images from this point on.
    # createToFileSystem downloads do not consult it.
    # The most common case is "all our images sit behind the same bearer
    # token", which has its own shorthand:
    URLImage.setDefaultBearerToken(Preferences.get("auth.token", None))

    # Or the explicit form, which can attach any header / cookie / timeout:
    URLImage.setDefaultRequestDecorator(lambda req: req.addRequestHeader("Authorization", "Bearer " + token))
    # end::graphics-java-071[]
