# Python twin of health-java-007 (Health.asciidoc).
from java.com.codename1.health import Health, WorkoutActivityType
from java.com.codename1.health.workout import WorkoutConfiguration, WorkoutLocationType
from java.com.codename1.io import Log


def snippet():
    # tag::health-java-007[]
    workouts = Health.getInstance().getWorkouts()

    def on_session(session, err):
        if err is not None:
            Log.e(err)
            return
        if not session.isLive():
            # Android phones and iOS before 26: the clock and the saved
            # record are real, but nothing is collected unless you feed
            # it -- from a sensor, from location, or by hand.
            Log.p("Recording; connect a strap for heart rate")
        session.start()

    workouts.startSession(WorkoutConfiguration()
            .setActivityType(WorkoutActivityType.RUNNING)
            .setLocationType(WorkoutLocationType.OUTDOOR)).onResult(on_session)
    # end::health-java-007[]
