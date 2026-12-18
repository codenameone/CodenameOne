# Python twin of promises-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.util.promise import Promise


def fail(err):
    # Functor.call declares no checked exception, hence the wrap
    raise RuntimeError(err)


def snippet():
    # tag::promises-java-002[]
    # then() pipes the return value of one step into the next, so each
    # Functor has to return something
    name = Promise.resolve("ada")
    # a rejection functor is optional -- omit it and the reason
    # passes through untouched to the next handler. Supply one, as
    # here, and it has to rethrow: anything RETURNED from it
    # RESOLVES the rest of the chain, so returning null would run
    # the steps below on a failure.
    name.then(
            lambda n: str(n).upper(),
            fail) \
        .then(lambda upper: "Hello " + str(upper)) \
        .ready(
            lambda msg: Log.p(str(msg)),
            lambda err: Log.e(err))
    # end::promises-java-002[]
