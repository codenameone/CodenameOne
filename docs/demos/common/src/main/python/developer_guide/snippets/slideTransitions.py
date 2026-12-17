# Python twin of slideTransitions.
from java.com.codename1.ui import Button, CheckBox, Form, TextArea, TextField, Toolbar
from java.com.codename1.ui.animations import CommonTransitions, FlipTransition
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.spinner import Picker


def snippet():
    # tag::slideTransitions[]
    Toolbar.setGlobalToolbar(True)
    hi = Form("Transitions", BoxLayout(BoxLayout.Y_AXIS))
    bg = hi.getContentPane().getUnselectedStyle()
    bg.setBgTransparency(255)
    bg.setBgColor(0xff0000)
    showTransition = Button("Show")
    pick = Picker()
    pick.setStrings("Slide", "SlideFade", "Cover", "Uncover", "Fade", "Flip")
    pick.setSelectedString("Slide")
    duration = TextField("10000", "Duration", 6, TextArea.NUMERIC)
    horizontal = CheckBox.createToggle("Horizontal")

    def pickChanged(e):
        s = pick.getSelectedString().lower()
        horizontal.setEnabled(s == "slide" or s.find("cover") > -1)

    pick.addActionListener(pickChanged)
    horizontal.setSelected(True)
    hi.add(showTransition).add(pick).add(duration).add(horizontal)

    dest = Form("Destination")
    bg = dest.getContentPane().getUnselectedStyle()
    bg.setBgTransparency(255)
    bg.setBgColor(0xff)
    dest.setBackCommand(
            dest.getToolbar().addCommandToLeftBar("Back", None, lambda e: hi.showBack()))

    def showIt(e):
        h = CommonTransitions.SLIDE_HORIZONTAL
        if not horizontal.isSelected():
            h = CommonTransitions.SLIDE_VERTICAL
        choice = pick.getSelectedString()
        if choice == "Slide":
            hi.setTransitionOutAnimator(CommonTransitions.createSlide(h, True, duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(CommonTransitions.createSlide(h, True, duration.getAsInt(3000)))
        elif choice == "SlideFade":
            hi.setTransitionOutAnimator(CommonTransitions.createSlideFadeTitle(True, duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(CommonTransitions.createSlideFadeTitle(True, duration.getAsInt(3000)))
        elif choice == "Cover":
            hi.setTransitionOutAnimator(CommonTransitions.createCover(h, True, duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(CommonTransitions.createCover(h, True, duration.getAsInt(3000)))
        elif choice == "Uncover":
            hi.setTransitionOutAnimator(CommonTransitions.createUncover(h, True, duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(CommonTransitions.createUncover(h, True, duration.getAsInt(3000)))
        elif choice == "Fade":
            hi.setTransitionOutAnimator(CommonTransitions.createFade(duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(CommonTransitions.createFade(duration.getAsInt(3000)))
        elif choice == "Flip":
            hi.setTransitionOutAnimator(FlipTransition(-1, duration.getAsInt(3000)))
            dest.setTransitionOutAnimator(FlipTransition(-1, duration.getAsInt(3000)))
        dest.show()

    showTransition.addActionListener(showIt)
    hi.show()
    # end::slideTransitions[]
