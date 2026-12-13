# Python twin of notifications-and-background-execution-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.background import ForegroundService


def snippet():
    # tag::notifications-and-background-execution-java-005[]
    def work(service):
        for i in range(0, 101):
            service.updateNotification("Downloading", str(i) + "%")
            # ... do a chunk of work ...

    svc = ForegroundService.start("downloads", "Downloading", "Please wait", None, work)
    # auto-stops when the task returns, or call svc.stop()
    # end::notifications-and-background-execution-java-005[]
