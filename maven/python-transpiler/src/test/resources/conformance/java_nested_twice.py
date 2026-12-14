# A class nested two deep, named through the imported outer class.
# CPython cannot import java.*, so the .out is written by hand. The class is
# Codename One's own, so the native conformance run has it on its class path.
from java.com.codename1.charts.renderers import XYSeriesRenderer

kind = XYSeriesRenderer.FillOutsideLine.Type.BOUNDS_ALL
print(kind.name())
print(XYSeriesRenderer.FillOutsideLine.Type.valueOf("BELOW").ordinal())
