# Python twin of scheduler-animation-time (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Form, Image
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler


def snippet():
    # tag::scheduler-animation-time[]
    scheduler = Scheduler()
    form = Form("Week", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()

    # Stop the clock, do what starts the animation, then move the clock
    # to the moment wanted: 80 milliseconds into what was started.
    scheduler.setAnimationTime(1000)
    # ... press an item and drag it ...
    scheduler.setAnimationTime(1080)

    frame = Image.createImage(max(1, scheduler.getWidth()), max(1, scheduler.getHeight()))
    scheduler.paintComponent(frame.getGraphics(), True)

    # Back to the real clock.
    scheduler.setAnimationTime(-1)
    # end::scheduler-animation-time[]
