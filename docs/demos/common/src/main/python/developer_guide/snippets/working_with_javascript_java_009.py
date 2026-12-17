# Python twin of working-with-javascript-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::working-with-javascript-java-009[]
    # The default. Opens a new tab while the browser still considers a
    # user gesture to be in progress, and navigates the page the app runs
    # in when it doesn't. Never shows a confirmation sheet.
    CN.setProperty("javascript.execute.target", "auto")

    # Always navigate the page the app runs in. Never blocked and never
    # prompts, but it unloads the app.
    CN.setProperty("javascript.execute.target", "_self")

    # Only ever open a new tab. When the browser blocks that, the port
    # shows a confirmation sheet whose OK button supplies the gesture the
    # browser wanted. This was the behavior before the property existed.
    CN.setProperty("javascript.execute.target", "_blank")

    CN.execute("https://www.codenameone.com/")
    # end::working-with-javascript-java-009[]
