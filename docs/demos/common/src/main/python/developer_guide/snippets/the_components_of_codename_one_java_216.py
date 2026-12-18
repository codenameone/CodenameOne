# Python twin of the-components-of-codename-one-java-216.
from java.com.codename1.components import ToastBar


def snippet():
    # tag::the-components-of-codename-one-java-216[]
    status = ToastBar.getInstance().createStatus()
    status.setMessage("Hello world")
    status.setShowProgressIndicator(True)
    status.show()
    # end::the-components-of-codename-one-java-216[]
