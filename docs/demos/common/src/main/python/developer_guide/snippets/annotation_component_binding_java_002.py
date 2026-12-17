# Python twin of annotation-component-binding-java-002.
from java.com.codename1.binding import Binders


class LoginModel:
    def __init__(self):
        self.name = None

    # tag::annotation-component-binding-java-002[]
    def setName(self, name):
        self.name = name
        Binders.notifyChanged(self)   # injected
    # end::annotation-component-binding-java-002[]
