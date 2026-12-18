# Python twin of maven-creating-cn1libs-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.testing import AbstractTest
from java.com.codename1.ui import CN
from java.java.lang import Boolean


# tag::maven-creating-cn1libs-java-004[]
class BluetoothDemoTest(AbstractTest):
    def runTest(self):
        # Skip cleanly off-simulator: a real device has no hook registered
        # and CN.canExecute will not return TRUE.
        if not Boolean.TRUE.equals(CN.canExecute("bluetooth:item2")):
            return True
        # Seed the simulator -- same effect as clicking "Add demo peripheral".
        CN.execute("bluetooth:item2")
        # now drive the public Bluetooth API as usual.
        return True
# end::maven-creating-cn1libs-java-004[]
