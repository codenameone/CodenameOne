# Python twin of annotation-json-xml-mapping-java-002.
from java.com.codename1.properties import Property, PropertyBusinessObject, PropertyIndex


# tag::annotation-json-xml-mapping-java-002[]
class Item(PropertyBusinessObject):
    def __init__(self):
        self.name = Property("name")
        self.qty = Property("qty")
        self.idx = PropertyIndex(self, "Item", self.name, self.qty)

    def getPropertyIndex(self):
        return self.idx
# end::annotation-json-xml-mapping-java-002[]
