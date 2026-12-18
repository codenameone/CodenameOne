# Python twin of advertising-java-003.
from java.com.codename1.ads import BannerAd
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form):
    # tag::advertising-java-003[]
    banner = BannerAd("ca-app-pub-xxx/yyy")
    form.add(BorderLayout.SOUTH, banner)
    banner.load()
    # end::advertising-java-003[]
