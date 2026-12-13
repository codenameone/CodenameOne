# Python twin of phone-number-verification-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import TextArea, TextField


def snippet():
    # tag::phone-number-verification-java-002[]
    code = TextField("", "Code", 6, TextArea.NUMERIC | TextArea.ONE_TIME_CODE)
    # end::phone-number-verification-java-002[]
    return code
