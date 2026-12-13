# Python twin of device-input-and-form-factors-java-004 (scripts/developer-guide/guide_languages.rb).


def snippet(drawingArea, erase, drawPoint):
    # tag::device-input-and-form-factors-java-004[]
    def on_stylus(e):
        pe = e.getPointerEvent()
        width = 1.0 + pe.getPressure() * 9.0  # pressure controls stroke width
        if pe.isEraser():
            erase(pe.getX(), pe.getY())
        else:
            drawPoint(pe.getX(), pe.getY(), width)
    drawingArea.addStylusListener(on_stylus)
    # end::device-input-and-form-factors-java-004[]
