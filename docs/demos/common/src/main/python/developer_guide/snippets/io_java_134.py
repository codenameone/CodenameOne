# Python twin of io-java-134 (scripts/developer-guide/guide_languages.rb).


# tag::io-java-134[]
class Pet:
    # Python has no @JsonProperty annotations, so the JSON keys are read here.
    def __init__(self, data):
        self.id = int(data.get("id"))
        self.name = data.get("name")
        self.photoUrls = data.get("photoUrls")
# end::io-java-134[]
