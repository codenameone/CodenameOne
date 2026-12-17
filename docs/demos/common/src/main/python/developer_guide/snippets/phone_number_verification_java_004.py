# Python twin of phone-number-verification-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import PhoneNumberField


def snippet(form):
    # tag::phone-number-verification-java-004[]
    phone = PhoneNumberField()
    form.add(phone)
    # the user picks Israel and types 50-123-4567; separators are dropped
    number = phone.getE164()  # "+972501234567"
    plausible = phone.isValid()
    # typing the trunk prefix they say out loud, 050-123-4567, keeps it:
    # "+9720501234567". Your sending service normalizes that -- see below.
    # end::phone-number-verification-java-004[]
    return number, plausible
