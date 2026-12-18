# Python twin of basics-java-018. The Java title uses a multiplication sign;
# this twin keeps to ASCII, as every Python source in the demos must.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import GridLayout


def snippet():
    # tag::basics-java-018[]
    hi = Form("Grid Layout 2x2", GridLayout(2, 2))
    (hi.add(Label("First"))
        .add(Label("Second"))
        .add(Label("Third"))
        .add(Label("Fourth"))
        .add(Label("Fifth")))
    hi.show()
    # end::basics-java-018[]
