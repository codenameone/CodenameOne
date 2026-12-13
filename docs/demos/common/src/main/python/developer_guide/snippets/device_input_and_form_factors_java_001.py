# Python twin of device-input-and-form-factors-java-001 (scripts/developer-guide/guide_languages.rb).


def snippet(myComponent, showContextMenu):
    # tag::device-input-and-form-factors-java-001[]
    def on_pointer_pressed(e):
        pe = e.getPointerEvent()
        if pe.isSecondaryButton():
            showContextMenu(pe.getX(), pe.getY())
        print("pressure=" + str(pe.getPressure()) + " type=" + str(pe.getPointerType()))
    myComponent.addPointerPressedListener(on_pointer_pressed)
    # end::device-input-and-form-factors-java-001[]
