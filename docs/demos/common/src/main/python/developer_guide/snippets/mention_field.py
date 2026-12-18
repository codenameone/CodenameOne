# Python twin of mention-field.
from java.com.codename1.components import MentionField
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::mention-field[]
    form = Form("Comment", BoxLayout.y())
    comment = MentionField()
    comment.setCandidates("Ada Lovelace", "Alan Turing", "Grace Hopper")
    comment.getTextField().setHint("Write a comment")
    comment.addActionListener(lambda e: Log.p("Will notify " + str(comment.getMentions())))
    form.add(comment)
    form.show()
    # end::mention-field[]
