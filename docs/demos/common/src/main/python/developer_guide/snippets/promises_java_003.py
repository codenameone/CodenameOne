# Python twin of promises-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.util.promise import Promise


def snippet():
    # tag::promises-java-003[]
    a = Promise.resolve("one")
    b = Promise.resolve("two")

    # all() rejects the moment any input rejects
    Promise.all(a, b).onSuccess(lambda values: Log.p("both arrived"))

    # allSettled() waits for every input whatever the outcome
    Promise.allSettled(a, b).onSuccess(lambda results: Log.p("all finished"))
    # end::promises-java-003[]
