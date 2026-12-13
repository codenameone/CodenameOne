# Python twin of miscellaneous-features-java-054 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.util import EasyThread
from java.java.lang import System


def snippet():
    # tag::miscellaneous-features-java-054[]
    e = EasyThread.start("Hi")

    def work():
        System.out.println("This is a thread")
        return 3

    result = e.run(work)
    # the worker stays alive waiting for more work, so release it when the
    # thread has nothing left to do
    e.killWhenIdle()
    # end::miscellaneous-features-java-054[]
