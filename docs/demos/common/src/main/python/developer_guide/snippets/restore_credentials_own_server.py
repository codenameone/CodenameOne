# Python twin of restore-credentials-own-server.
from java.com.codename1.io.rest import Rest
from java.com.codename1.io.webauthn import RestoreCredentials
from java.java.io import IOException

SERVER = "https://api.example.com"


def snippet():
    # tag::restore-credentials-own-server[]
    def ok(r):
        code = r.getResponseCode()
        if code < 200 or code >= 300:
            raise IOException("Server answered HTTP " + str(code))
        return r.getResponseData()

    class OwnServer(RestoreCredentials.Server):
        def creationOptions(self):
            return ok(Rest.post(SERVER + "/restore-key/options").followRedirects(False).getAsString())

        def register(self, registrationResponseJson):
            ok(Rest.post(SERVER + "/restore-key").jsonContent()
               .body(registrationResponseJson).followRedirects(False).getAsString())

        def requestOptions(self):
            return ok(Rest.post(SERVER + "/restore/options").followRedirects(False).getAsString())

        def revoke(self, credentialId):
            r = Rest.delete(SERVER + "/restore-key/" + credentialId).followRedirects(False).getAsString()
            if r.getResponseCode() != 404:
                ok(r)

        def signIn(self, authenticationResponseJson):
            r = (Rest.post(SERVER + "/restore").jsonContent()
                 .body(authenticationResponseJson).followRedirects(False).getAsString())
            # False deletes the key on the device: answer it only for a key
            # the server refused, never for an outage.
            if r.getResponseCode() == 401 or r.getResponseCode() == 403:
                return False
            ok(r)
            return True

    RestoreCredentials.setServer(OwnServer())
    # end::restore-credentials-own-server[]
