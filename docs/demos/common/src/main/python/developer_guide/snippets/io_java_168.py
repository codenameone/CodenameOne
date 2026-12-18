# Python twin of io-java-168.
from java.com.codename1.properties import PreferencesObject


def snippet(settingsInstance, companyName):
    # tag::io-java-168[]
    PreferencesObject.create(settingsInstance) \
        .setPrefix("MySettings-") \
        .setName(companyName, "company") \
        .bind()
    # end::io-java-168[]
