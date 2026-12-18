# Python twin of io-java-134-call (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io.rest import Rest


class Pet:
    def __init__(self, data):
        self.id = int(data.get("id"))
        self.name = data.get("name")
        self.photoUrls = data.get("photoUrls")


def renderPet(pet):
    pass


def snippet(baseUrl, petId, token):
    # tag::io-java-134-call[]
    # Call site
    def onPet(response):
        pet = Pet(response.getResponseData())  # already a Pet -- no Map casts
        renderPet(pet)

    (Rest.get(baseUrl + "/pet/" + petId)
        .header("Authorization", "Bearer " + token)
        .acceptJson()
        .fetchAsJsonMap(onPet))
    # end::io-java-134-call[]
