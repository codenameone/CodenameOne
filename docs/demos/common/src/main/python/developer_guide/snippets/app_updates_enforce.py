# Python twin of app-updates-enforce (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.system import AppUpdates


def snippet():
    # tag::app-updates-enforce[]
    # In start(), after showing the first form: prompts for a recommended
    # update and blocks the app on a required one.
    AppUpdates.enforce()
    # end::app-updates-enforce[]
