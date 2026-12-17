# Python twin of annotation-json-xml-mapping-java-003.
from java.com.codename1.mapping import Mapper, Mappers


class LatLon:
    def __init__(self):
        self.lat = 0.0
        self.lon = 0.0


# tag::annotation-json-xml-mapping-java-003[]
# A type from a third-party package the build cannot annotate.
class LatLonMapper(Mapper):
    def type(self):
        return LatLon

    def toMap(self, instance):
        return {"lat": float(instance.lat), "lon": float(instance.lon)}

    def fromMap(self, values):
        out = LatLon()
        out.lat = _number(values.get("lat"))
        out.lon = _number(values.get("lon"))
        return out

    def xmlRootName(self):
        return "latLon"

    def writeXml(self, instance, root):
        root.setAttribute("lat", str(instance.lat))
        root.setAttribute("lon", str(instance.lon))

    def readXml(self, root):
        out = LatLon()
        out.lat = float(root.getAttribute("lat"))
        out.lon = float(root.getAttribute("lon"))
        return out


def _number(value):
    # Read a number as a Python number; a map from elsewhere may hold any numeric type.
    return float(value) if value is not None else 0.0


def register_mappers():
    Mappers.register(LatLonMapper())
# end::annotation-json-xml-mapping-java-003[]
