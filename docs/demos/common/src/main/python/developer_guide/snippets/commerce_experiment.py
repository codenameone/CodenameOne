# Python twin of commerce-experiment.
from java.com.codename1.payment import CommerceManager
from java.java.lang import Thread


def snippet():
    # tag::commerce-experiment[]
    def load():
        offerings = CommerceManager.getInstance().getOfferings()
        experiment = offerings.getExperimentId()    # null when not in one
        variant = offerings.getExperimentVariant()

    Thread(load).start()
    # end::commerce-experiment[]
