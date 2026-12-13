# Python twin of working-with-javascript-splash-appearance (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::working-with-javascript-splash-appearance[]
    CN.setProperty("platformHint.javascript.splashAppearance", "dark")  # or "light"
    CN.setProperty("platformHint.javascript.splashAppearance", None)  # follow the browser again
    # end::working-with-javascript-splash-appearance[]
