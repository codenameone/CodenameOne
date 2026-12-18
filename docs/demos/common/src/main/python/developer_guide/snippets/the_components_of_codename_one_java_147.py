# Python twin of the-components-of-codename-one-java-147.
from java.com.codename1.ui import TextField


def automoveToNext(a, b):
    pass  # the masking helper is the listing that follows this one


def snippet():
    # tag::the-components-of-codename-one-java-147[]
    num1 = TextField("", "", 5, TextField.NUMERIC)
    num2 = TextField("", "", 5, TextField.NUMERIC)
    num3 = TextField("", "", 5, TextField.NUMERIC)
    num4 = TextField("", "", 5, TextField.NUMERIC)
    # the first three are trimmed to four by automoveToNext when the fifth
    # digit arrives; the last one has no successor, so it needs a limit
    num4.setMaxSize(4)
    automoveToNext(num1, num2)
    automoveToNext(num2, num3)
    automoveToNext(num3, num4)
    # end::the-components-of-codename-one-java-147[]
