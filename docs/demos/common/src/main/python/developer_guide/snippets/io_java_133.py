# Python twin of io-java-133.
from java.com.codename1.io.rest import Rest


def snippet(token, renderItems):
    # tag::io-java-133[]
    def onItems(response):
        items = response.getResponseData()
        renderItems(items)

    Rest.get("https://api.example.com/items") \
        .header("Authorization", "Bearer " + token) \
        .acceptJson() \
        .fetchAsJsonList(onItems)
    # end::io-java-133[]
