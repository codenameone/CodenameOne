# Python twin of security-java-030.
from java.com.codename1.io import Storage


class MyCustomStorageSubclass(Storage):
    pass


def snippet():
    # tag::security-java-030[]
    Storage.setStorageInstance(MyCustomStorageSubclass())
    # end::security-java-030[]
