# Python twin of io-java-175.
from java.com.codename1.ui import TextField


def snippet(emailTf):
    # tag::io-java-175[]
    emailTf.setConstraint(TextField.EMAILADDR)
    # end::io-java-175[]
