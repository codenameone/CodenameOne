# Python twin of annotation-json-xml-mapping-java-001.
from java.com.codename1.mapping import Mapper, Mappers
from java.com.codename1.xml import Element


class User:
    def __init__(self):
        self.first_name = None
        self.age = 0
        self.role = None


# tag::annotation-json-xml-mapping-java-001[]
class UserMapper(Mapper):
    # The mapper is registered in place of the @Mapped annotation: it names the
    # JSON key ("first_name") and the XML element ("first") the annotations did.
    def type(self):
        return User

    def toMap(self, user):
        # The role is an attribute in XML and left out of JSON.
        return {"first_name": user.first_name, "age": user.age}

    def fromMap(self, values):
        user = User()  # <1>
        user.first_name = values.get("first_name")
        user.age = values.get("age", 0)
        return user

    def xmlRootName(self):
        return "user"

    def writeXml(self, user, root):
        root.setAttribute("role", user.role)
        first = Element("first")
        first.setText(user.first_name)
        root.addChild(first)

    def readXml(self, root):
        user = User()
        user.role = root.getAttribute("role")
        user.first_name = root.getFirstChildByTagName("first").getText()
        return user


def register_mappers():
    Mappers.register(UserMapper())
# end::annotation-json-xml-mapping-java-001[]
