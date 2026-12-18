# Python twin of the-components-of-codename-one-java-152.
from java.com.codename1.components import ClearableTextField
from java.com.codename1.ui import TextField


def snippet(cnt):
    myTextField = TextField()
    # tag::the-components-of-codename-one-java-152[]
    cnt.add(ClearableTextField.wrap(myTextField))
    # end::the-components-of-codename-one-java-152[]
