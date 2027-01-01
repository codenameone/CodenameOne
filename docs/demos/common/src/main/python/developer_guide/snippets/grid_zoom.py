# Python twin of grid-zoom.


def snippet(grid, status):
    # tag::grid-zoom[]
    grid.setZoom(1.5)
    grid.setZoomGestures(True)
    status.setText(str(round(grid.getZoom() * 100)) + "%")
    grid.addZoomListener(lambda e: status.setText(str(round(grid.getZoom() * 100)) + "%"))
    # end::grid-zoom[]
