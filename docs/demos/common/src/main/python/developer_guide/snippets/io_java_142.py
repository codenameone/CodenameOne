# Python twin of io-java-142 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Externalizable, Util


class MyClass(Externalizable):
    def __init__(self, name=""):
        self.name = name

    def getVersion(self):
        return 1

    def externalize(self, out):
        out.writeUTF(self.name)

    def internalize(self, version, inp):
        self.name = inp.readUTF()

    def getObjectId(self):
        return "MyClass"


def snippet():
    # tag::io-java-142[]
    # The class itself is passed where Java takes a Class.
    Util.register("MyClass", MyClass)
    # end::io-java-142[]
