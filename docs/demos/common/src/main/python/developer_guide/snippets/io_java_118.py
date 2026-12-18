# Python twin of io-java-118.
from java.com.codename1.processing import Result


def snippet(input):
    # tag::io-java-118[]
    result = Result.fromContent(input, Result.XML)
    country = result.getAsString("/result/address_component[type='country']/long_name")
    region = result.getAsString("/result/address_component[type='administrative_area_level_1']/long_name")
    city = result.getAsString("/result/address_component[type='locality']/long_name")
    # end::io-java-118[]
