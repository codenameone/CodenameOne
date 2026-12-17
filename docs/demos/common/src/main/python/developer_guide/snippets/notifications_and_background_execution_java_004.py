# Python twin of notifications-and-background-execution-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.background import BackgroundWork, BackgroundWorker, WorkRequest
from java.com.codename1.ui import Display
from java.java.lang import Boolean


# tag::notifications-and-background-execution-java-004[]
# The platform may rebuild this after the app process was killed, so it
# needs a public no-argument constructor and can rely on nothing from the
# foreground app -- state arrives through the input data.
class SyncWorker(BackgroundWorker):
    def performWork(self, id, inputData, deadline, onComplete):
        # the real work goes here; inputData carries whatever the request
        # was scheduled with, because no foreground state survives
        account = inputData.get("account")
        ok = account is not None
        # TRUE for done. FALSE asks for a retry on Android; the iOS port
        # ignores the value, so do not rely on it to recover from failure
        onComplete.onSucess(Boolean.valueOf(ok))


def schedule_sync():
    # on iOS the id must appear in BGTaskSchedulerPermittedIdentifiers, and
    # it gets there only if you ask: ios.usesBackgroundProcessing=true
    # declares <packageName>.processing, which is what this derives
    task_id = Display.getInstance().getProperty("package_name", "") + ".processing"
    req = (WorkRequest.builder(task_id, SyncWorker)
           .setRequiresNetwork(True)
           .setRequiresCharging(True)
           .setPeriodic(6 * 60 * 60 * 1000)
           .putInputData("account", "primary")
           .build())
    BackgroundWork.schedule(req)
# end::notifications-and-background-execution-java-004[]
