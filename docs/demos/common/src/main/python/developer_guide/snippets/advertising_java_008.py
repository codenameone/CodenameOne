# Python twin of advertising-java-008.
from java.com.codename1.ads import NativeAdLoader
from java.com.codename1.io import Log


def snippet(feed, buildSponsoredRow):
    # tag::advertising-java-008[]
    if NativeAdLoader.isSupported():
        NativeAdLoader("ca-app-pub-xxx/yyy").load(None,
                lambda ad: feed.addComponent(buildSponsoredRow(ad)),  # your own layout
                lambda err: Log.p(str(err)))
    # end::advertising-java-008[]
