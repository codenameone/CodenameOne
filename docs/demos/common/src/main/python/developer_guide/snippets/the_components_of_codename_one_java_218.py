# Python twin of the-components-of-codename-one-java-218.
from java.com.codename1.components import ToastBar


def snippet():
    # tag::the-components-of-codename-one-java-218[]
    status = ToastBar.getInstance().createStatus()
    status.setMessage("Hello world")
    status.showDelayed(300)  # Wait 300 ms to show the status

    # ... Some time later, clear the status... This may be before it shows at all
    status.clear()
    # end::the-components-of-codename-one-java-218[]
