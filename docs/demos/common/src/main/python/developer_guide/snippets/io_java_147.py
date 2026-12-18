# Python twin of io-java-147.
from java.com.codename1.components import InfiniteProgress


def snippet(request):
    # tag::io-java-147[]
    ip = InfiniteProgress()
    dlg = ip.showInifiniteBlocking()
    request.setDisposeOnCompletion(dlg)
    # end::io-java-147[]
