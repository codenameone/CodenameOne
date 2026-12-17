# Python twin of permissions (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.system import Permissions


def snippet():
    # tag::permissions[]
    status = Permissions.check(Permissions.CAMERA)
    if status != Permissions.GRANTED:
        status = Permissions.request(Permissions.CAMERA,
                "The camera scans the receipt")
    if status == Permissions.DENIED_PERMANENTLY:
        Log.p("Ask the user to enable the camera in Settings")
    # end::permissions[]
