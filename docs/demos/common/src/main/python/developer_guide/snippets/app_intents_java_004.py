# Python twin of app-intents-java-004.
from java.com.codename1.intents import Intents
from java.com.codename1.router import Navigation


def snippet(recentOrders):
    # tag::app-intents-java-004[]
    # After a sync, off the EDT
    Intents.index(recentOrders)

    # In init(), so a tap that cold-started the app is delivered as soon as possible
    Intents.setSelectionHandler(lambda entity: Navigation.navigate("/orders/" + str(entity.getId())))
    # end::app-intents-java-004[]
