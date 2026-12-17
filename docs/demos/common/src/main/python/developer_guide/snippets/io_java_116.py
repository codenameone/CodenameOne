# Python twin of io-java-116.
from java.com.codename1.io import JSONWriter


def snippet(email, password):
    # tag::io-java-116[]
    body = (JSONWriter.object()
            .put("email", email)
            .put("password", password)
            .toJson())

    coords = (JSONWriter.array()
            .add(JSONWriter.object().put("lat", 37.7749).put("lng", -122.4194))
            .add(JSONWriter.object().put("lat", 51.5074).put("lng",   -0.1278))
            .toJson())
    # end::io-java-116[]
