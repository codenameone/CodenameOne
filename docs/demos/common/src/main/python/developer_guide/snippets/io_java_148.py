# Python twin of io-java-148.
from java.com.codename1.io import Log
from java.com.codename1.system import DefaultCrashReporter


def snippet():
    # tag::io-java-148[]
    Log.setReportingLevel(Log.REPORTING_DEBUG)
    DefaultCrashReporter.init(True, 2)
    # end::io-java-148[]
