# Python twin of the-components-of-codename-one-java-153.
from java.com.codename1.ui import TextField
from java.com.codename1.ui.validation import LengthConstraint, NumericConstraint, Validator


def snippet():
    title = TextField()
    price = TextField()
    # tag::the-components-of-codename-one-java-153[]
    val = Validator()
    val.addConstraint(title, LengthConstraint(2))
    val.addConstraint(price, NumericConstraint(True))
    # end::the-components-of-codename-one-java-153[]
