# Python twin of working-with-javascript-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::working-with-javascript-java-007[]
    CN.setProperty("platformHint.javascript.backsideHooksInterval", "1000")

    # Now your app will process media.play() and Display.execute(null) calls
    # once per second (1000ms). If play() or execute() has been called anytime
    # in that second (since the last poll), it will seamlessly process the
    # request.


    # To disable polling, just set it to an interval 0 or lower.
    # for example, CN.setProperty("platformHint.javascript.backsideHooksInterval", "0");
    # end::working-with-javascript-java-007[]
