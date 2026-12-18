# Python twin of io-java-141.
from java.com.codename1.io.services import CachedData, CachedDataService
from java.com.codename1.io import Storage


def snippet():
    # tag::io-java-141[]
    CachedDataService.register()
    d = Storage.getInstance().readObject("LocallyCachedData")

    if d is None:
        d = CachedData()
        d.setUrl("https://....")
    data = d

    # check if there is a new version of this on the server
    def onUpdated(ev):
        # the fresh copy arrives on the event, updateData leaves ours alone
        fresh = ev.getMetaData()
        # the service fills in the bytes and validators but not the URL
        fresh.setUrl(data.getUrl())
        Storage.getInstance().writeObject("LocallyCachedData", fresh)

    CachedDataService.updateData(data, onUpdated)
    # end::io-java-141[]
