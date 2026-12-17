# Python twin of the-components-of-codename-one-java-196.
from java.com.codename1.io import Log


def snippet(bc):
    # tag::the-components-of-codename-one-java-196[]
    res = bc.executeAndWait("callback.onSuccess(3+4)")
    Log.p("The result was " + str(res.getInt()))
    # end::the-components-of-codename-one-java-196[]
