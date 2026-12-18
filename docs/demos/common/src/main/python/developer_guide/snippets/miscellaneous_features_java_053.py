# Python twin of miscellaneous-features-java-053 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet(e, doThisOnTheThread, onEDTGotResult):
    # tag::miscellaneous-features-java-053[]
    # the result callback runs on the EasyThread, not the EDT, so anything
    # that touches the UI has to be marshalled back explicitly
    e.run(lambda success: success.onSucess(doThisOnTheThread()),
          lambda myResult: Display.getInstance().callSerially(lambda: onEDTGotResult(myResult)))
    # end::miscellaneous-features-java-053[]
