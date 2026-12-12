# Python twin of io-java-136.
from java.com.codename1.io.rest import Rest


def snippet(fromPhone, accountSID, destinationPhone, authToken):
    # tag::io-java-136[]
    result = Rest.post("https://api.twilio.com/2010-04-01/Accounts/" + accountSID + "/Messages.json") \
        .queryParam("To", destinationPhone) \
        .queryParam("From", fromPhone) \
        .queryParam("Body", "Hello World") \
        .basicAuth(accountSID, authToken) \
        .getAsJsonMap()
    # end::io-java-136[]
