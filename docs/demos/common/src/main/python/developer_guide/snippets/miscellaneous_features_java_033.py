# Python twin of miscellaneous-features-java-033 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::miscellaneous-features-java-033[]
    can = Display.getInstance().canExecute("imdb:///find?q=godfather")
    if can is not None and can:
        Display.getInstance().execute("imdb:///find?q=godfather")
    else:
        Display.getInstance().execute("http://www.imdb.com")
    # end::miscellaneous-features-java-033[]
