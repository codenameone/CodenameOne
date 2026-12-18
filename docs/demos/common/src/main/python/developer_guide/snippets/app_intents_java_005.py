# Python twin of app-intents-java-005.
from java.com.codename1.intents import Intents


def snippet(orderId):
    # tag::app-intents-java-005[]
    Intents.removeFromIndex("order", orderId)
    # end::app-intents-java-005[]
