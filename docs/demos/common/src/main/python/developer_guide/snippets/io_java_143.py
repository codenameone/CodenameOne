# Python twin of io-java-143 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Externalizable


# tag::io-java-143[]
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
# end::io-java-143[]
