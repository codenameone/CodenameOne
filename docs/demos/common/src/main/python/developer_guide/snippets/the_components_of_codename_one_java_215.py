# Python twin of the-components-of-codename-one-java-215.
from java.com.codename1.components import ToastBar


def snippet():
    # tag::the-components-of-codename-one-java-215[]
    status = ToastBar.getInstance().createStatus()
    status.setMessage("Downloading your file...")
    status.show()

    #  ... Later on when download completes
    status.clear()
    # end::the-components-of-codename-one-java-215[]
