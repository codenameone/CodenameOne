# Python twin of the-components-of-codename-one-java-163.
from java.com.codename1.io import ConnectionRequest, JSONParser, Log, NetworkManager
from java.java.io import ByteArrayInputStream, InputStreamReader


def snippet():
    # tag::the-components-of-codename-one-java-163[]
    pageNumber = 1

    def fetchPropertyData(text):
        nonlocal pageNumber
        try:
            r = ConnectionRequest()
            r.setPost(False)
            r.setUrl("https://api.nestoria.co.uk/api")
            r.addArgument("pretty", "0")
            r.addArgument("action", "search_listings")
            r.addArgument("encoding", "json")
            r.addArgument("listing_type", "buy")
            r.addArgument("page", str(pageNumber))
            pageNumber += 1
            r.addArgument("country", "uk")
            r.addArgument("place_name", text)
            NetworkManager.getInstance().addToQueueAndWait(r)
            result = JSONParser().parseJSON(InputStreamReader(ByteArrayInputStream(r.getResponseData()), "UTF-8"))
            response = result.get("response")
            return response.get("listings")
        except Exception as err:
            Log.e(err)
            return None
    # end::the-components-of-codename-one-java-163[]
