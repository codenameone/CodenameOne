# Python twin of io-java-135 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io.rest import Rest


class Album:
    def __init__(self, data):
        self.id = int(data.get("id"))
        self.title = data.get("title")


def renderAlbums(albums):
    pass


def snippet(baseUrl, token):
    # tag::io-java-135[]
    def onAlbums(response):
        albums = [Album(item) for item in response.getResponseData()]
        renderAlbums(albums)

    (Rest.get(baseUrl + "/albums")
        .header("Authorization", "Bearer " + token)
        .acceptJson()
        .fetchAsJsonList(onAlbums))
    # end::io-java-135[]
