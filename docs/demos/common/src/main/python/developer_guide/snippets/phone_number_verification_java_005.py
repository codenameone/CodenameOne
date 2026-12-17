# Python twin of phone-number-verification-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import PhoneNumberField


def snippet(lastNumberWeSawForThisUser):
    # tag::phone-number-verification-java-005[]
    phone = PhoneNumberField()
    phone.setCountries([
        PhoneNumberField.findCountry("IL"),
        PhoneNumberField.findCountry("US"),
        PhoneNumberField.findCountry("GB")
    ])
    phone.setE164(lastNumberWeSawForThisUser())
    # end::phone-number-verification-java-005[]
    return phone
