# Python twin of rating-avatars.
from java.com.codename1.components import Avatar, AvatarGroup, RatingBar
from java.com.codename1.io import Log
from java.com.codename1.ui.spinner import Picker


def snippet():
    # tag::rating-avatars[]
    rating = RatingBar(5)
    rating.setStep(0.5)
    rating.addActionListener(lambda e: Log.p("Rated " + str(rating.getValue())))

    team = AvatarGroup(4)
    team.addAvatar(Avatar("Ada Lovelace", None))
    team.addAvatar(Avatar("Grace Hopper", None))
    team.addAvatar(Avatar("Alan Turing", None))

    currency = Picker()
    currency.setStrings("USD", "EUR", "GBP", "JPY")
    currency.setSearchable(True)
    currency.setHint("Currency")
    currency.addActionListener(lambda e: Log.p("Picked " + str(currency.getSelectedString())))
    # end::rating-avatars[]
