# Python twin of io-java-144.
from java.com.codename1.io import Externalizable


class Cookie(Externalizable):
    name = None
    value = None
    domain = None
    expires = 0

    def getVersion(self):
        return 1

    def getObjectId(self):
        return "Cookie"

    # tag::io-java-144[]
    def externalize(self, out):
        out.writeUTF(self.name)
        if self.value is not None:
            out.writeBoolean(True)
            out.writeUTF(self.value)
        else:
            out.writeBoolean(False)
        if self.domain is not None:
            out.writeBoolean(True)
            out.writeUTF(self.domain)
        else:
            out.writeBoolean(False)
        out.writeLong(self.expires)

    def internalize(self, version, in_):
        self.name = in_.readUTF()
        if in_.readBoolean():
            self.value = in_.readUTF()
        if in_.readBoolean():
            self.domain = in_.readUTF()
        self.expires = in_.readLong()
    # end::io-java-144[]
