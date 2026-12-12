# Python twin of miscellaneous-features-java-052 (scripts/developer-guide/python_twins.rb).


def snippet(e, doThisOnTheThread):
    # tag::miscellaneous-features-java-052[]
    e.run(lambda: doThisOnTheThread())
    # end::miscellaneous-features-java-052[]
