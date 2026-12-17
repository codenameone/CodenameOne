# Python twin of io-java-146.
from java.com.codename1.io import Externalizable, Util
from java.java.util import Date


# tag::io-java-146[]
class MyClass(Externalizable):
    VERSION = 2
    name = None
    value = None
    domain = None
    date = None
    expires = 0

    def getVersion(self):
        return self.VERSION

    def getObjectId(self):
        return "MyClass"

    def externalize(self, out):
        Util.writeUTF(self.name, out)
        Util.writeUTF(self.value, out)
        Util.writeUTF(self.domain, out)
        if self.date is not None:
            out.writeBoolean(True)
            out.writeLong(self.date.getTime())
        else:
            out.writeBoolean(False)
        out.writeLong(self.expires)

    def internalize(self, version, in_):
        self.name = Util.readUTF(in_)
        self.value = Util.readUTF(in_)
        self.domain = Util.readUTF(in_)
        if version > 1:
            has_date = in_.readBoolean()
            if has_date:
                self.date = Date(in_.readLong())
        self.expires = in_.readLong()
# end::io-java-146[]
