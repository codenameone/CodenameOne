# Python twin of remote-config.
from java.com.codename1.cloud import FirebaseRemoteConfigProvider, RemoteConfig
from java.com.codename1.io import Log


def snippet():
    # tag::remote-config[]
    config = RemoteConfig(FirebaseRemoteConfigProvider(
        "my-project", "WEB_API_KEY", "1:1234567890:web:abcdef"))
    defaults = {"new_checkout": False, "max_items": 20}
    config.setDefaults(defaults)
    config.setMinimumFetchInterval(60 * 60 * 1000)

    def on_activated(changed):
        Log.p("New checkout: " + str(config.getBoolean("new_checkout")))

    config.fetchAndActivate().ready(on_activated)
    # end::remote-config[]
