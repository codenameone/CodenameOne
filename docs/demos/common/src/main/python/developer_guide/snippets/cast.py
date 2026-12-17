# Python twin of cast (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import Cast, GoogleCast


def snippet():
    # tag::cast[]
    cast = GoogleCast.getInstance()
    if not cast.isSupported():
        cast = Cast.getPlatform()
    session = cast

    def on_state(state):
        if state == Cast.STATE_CONNECTED:
            session.load("https://example.com/movie.mp4", "video/mp4",
                    "Movie", "Trailer", None, 0)
    session.addStateListener(on_state)
    session.showRoutePicker()
    # end::cast[]
