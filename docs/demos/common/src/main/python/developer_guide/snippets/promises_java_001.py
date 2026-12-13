# Python twin of promises-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.util.promise import Promise
from java.com.codename1.io import Log


def snippet():
    # tag::promises-java-001[]
    def work(resolve, reject):
        # called once, on whatever thread you start the work from
        Log.p("working")
        resolve.call("hello")

    greeting = Promise(work)

    # ready() attaches both callbacks to this promise. Chaining
    # onSuccess().onFail() instead would attach the failure handler to the
    # promise onSuccess returns, which has already put the default casting
    # rejection functor in the way
    greeting.ready(
            lambda value: Log.p(value),
            lambda err: Log.e(err))
    # end::promises-java-001[]
