# Python twin of the-components-of-codename-one-java-197.
from java.com.codename1.io import Log


def snippet(bc):
    # tag::the-components-of-codename-one-java-197[]
    bc.execute(
        "$('#somebutton').click(function(){callback.onSuccess('Button was clicked')})",
        lambda res: Log.p(res.toString())
    )
    # end::the-components-of-codename-one-java-197[]
