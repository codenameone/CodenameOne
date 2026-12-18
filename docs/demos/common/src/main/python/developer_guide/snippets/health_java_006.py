# Python twin of health-java-006.
from java.com.codename1.health import Health, HealthDataType, SubscriptionRequest
from java.com.codename1.ui import Display


def snippet(StepWatcher):
    # tag::health-java-006[]
    request = (SubscriptionRequest("steps-v1")
               .addType(HealthDataType.STEPS)
               .setIncludeDeletions(True))

    sub = Health.getInstance().getStore().subscribe(request, StepWatcher)

    if not sub.isPushDelivery():
        # Android: Health Connect never wakes the app. Drain from your
        # background-fetch handler instead of assuming push.
        Display.getInstance().setPreferredBackgroundFetchInterval(900)
    # end::health-java-006[]
    return sub
