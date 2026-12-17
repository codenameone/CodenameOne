# Python twin of swipe-deck.
from java.com.codename1.components import SwipeDeck
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, Label


def snippet():
    # tag::swipe-deck[]
    deck = SwipeDeck()
    deck.addCard(Label("First"))
    deck.addCard(Label("Second"))
    deck.addCard(Label("Third"))
    deck.setSwipeListener(lambda card, direction:
                          Log.p("Liked" if direction == SwipeDeck.RIGHT else "Passed"))
    undo = Button("Undo")
    undo.addActionListener(lambda e: deck.undo())
    # end::swipe-deck[]
