# Python twin of advertising-java-005.
from java.com.codename1.ads import AdManager, InterstitialAd


def snippet():
    # tag::advertising-java-005[]
    AdManager.bindInterstitialOnTransition(InterstitialAd("ca-app-pub-xxx/yyy"), 60000)
    # end::advertising-java-005[]
