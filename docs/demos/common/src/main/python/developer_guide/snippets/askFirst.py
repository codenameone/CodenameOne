# Python twin of askFirst (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity
from java.com.codename1.ui import Dialog


def snippet(held):
    # tag::askFirst[]
    def askBeforeMovingTheUser():
        Continuity.setAutoRestore(False)

        def stateReceived(state):
            nonlocal held
            held = state
            if Dialog.show("Continue?", "Pick up \"" + state.getTitle() + "\" from your other device?", "Continue", "Stay here"):
                Continuity.restore(held)
            else:
                # Declining is a decision, and it has to be recorded. Returning false alone
                # only suppresses the state for THIS run -- false also means "keep it, I will
                # prompt again later" -- so without this the relay's unchanged document asks
                # the same question after every relaunch.
                Continuity.acknowledge(state)
            # Consumed either way: the decision has been made here, and recorded either way.
            return False
        Continuity.addContinuationListener(stateReceived)
    # end::askFirst[]
