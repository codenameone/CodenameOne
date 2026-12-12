# Python twin of accessibility-semantics-traversal (scripts/developer-guide/python_twins.rb).


def snippet(cancel, continueButton, help):
    # tag::accessibility-semantics-traversal[]
    cancel.getSemantics().setSortKey(1)
    continueButton.getSemantics().setSortKey(2)
    help.getSemantics().setTraversalAfter(continueButton)
    # end::accessibility-semantics-traversal[]
