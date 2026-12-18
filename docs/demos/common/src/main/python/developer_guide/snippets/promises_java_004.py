# Python twin of promises-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.util.promise import Promise


def snippet(asyncCall):
    # tag::promises-java-004[]
    # an AsyncResource-returning API becomes a Promise
    p = Promise.promisify(asyncCall())

    # and back again, for an API that expects AsyncResource
    back = p.asAsyncResource()

    # await() blocks with invokeAndBlock, so it is safe on the EDT; it
    # raises if the promise rejected
    value = p.await_()
    Log.p(str(value) + back.getClass().getName())
    # end::promises-java-004[]
