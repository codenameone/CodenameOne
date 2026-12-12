# Python twin of the-components-of-codename-one-java-217.
from java.com.codename1.components import ToastBar


def snippet():
    # tag::the-components-of-codename-one-java-217[]
    status = ToastBar.getInstance().createStatus()
    status.setMessage("Hello world")
    status.setExpires(3000)  # only show the status for 3 seconds, then have it automatically clear
    status.show()
    # end::the-components-of-codename-one-java-217[]
