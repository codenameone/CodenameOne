# Python twin of io-java-145.
from java.com.codename1.io import Externalizable, Util


class Cookie(Externalizable):
    name = None
    value = None
    domain = None
    expires = 0

    def getVersion(self):
        return 1

    def getObjectId(self):
        return "Cookie"

    # tag::io-java-145[]
    def externalize(self, out):
        Util.writeUTF(self.name, out)
        Util.writeUTF(self.value, out)
        Util.writeUTF(self.domain, out)
        out.writeLong(self.expires)

    def internalize(self, version, in_):
        self.name = Util.readUTF(in_)
        self.value = Util.readUTF(in_)
        self.domain = Util.readUTF(in_)
        self.expires = in_.readLong()
    # end::io-java-145[]
