# Python twin of miscellaneous-features-java-044 (scripts/developer-guide/guide_languages.rb).


def snippet(fetchResourceFile):
    # tag::miscellaneous-features-java-044[]
    res = fetchResourceFile()
    locales = res.listL10NLocales("Bundle")
    # end::miscellaneous-features-java-044[]
