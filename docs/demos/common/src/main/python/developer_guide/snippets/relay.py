# Python twin of relay.
from java.com.codename1.continuity import Continuity, RestStateRelay


# tag::relay[]
class _AppRelay(RestStateRelay):
    def __init__(self, session):
        super().__init__("https://api.example.com/continuity")
        self.session = session

    def getToken(self):
        return self.session.getAccessToken()


def use_my_own_endpoint(session):
    Continuity.setRelay(_AppRelay(session))
# end::relay[]
