# Python twin of linkify.
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import Log
from java.com.codename1.util import Linkify


def snippet():
    # tag::linkify[]
    message = "Write to help@example.com or visit www.codenameone.com"
    about = SpanLabel(message)
    about.setAutoLink(True)
    links = Linkify.find(message)
    Log.p("Found " + str(len(links)) + " links, the first opens " + str(links[0].getUri()))
    # end::linkify[]
