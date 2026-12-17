# Python twin of in-car-experiences-java-001.
from java.com.codename1.car import Car, CarApplication, CarListTemplate, CarRow, CarScreen


def play():
    pass


class AlbumsScreen(CarScreen):
    pass


class PlaylistsScreen(CarScreen):
    pass


def snippet():
    # tag::in-car-experiences-java-001[]
    class MyApp:
        def init(self, context):
            # ... normal app init ...
            Car.setApplication(MyCarApplication())

    class MyCarApplication(CarApplication):
        def onCreateRootScreen(self, context):
            return LibraryScreen()

    class LibraryScreen(CarScreen):
        def onCreateTemplate(self):
            return (CarListTemplate().setTitle("Library")
                .addRow(CarRow("Now Playing").setText("Daft Punk - Discovery")
                    .setOnAction(lambda ctx: play()))
                .addRow(CarRow("Albums").setBrowsable(True)
                    .setOnAction(lambda ctx: ctx.pushScreen(AlbumsScreen())))
                .addRow(CarRow("Playlists").setBrowsable(True)
                    .setOnAction(lambda ctx: ctx.pushScreen(PlaylistsScreen()))))

    # end::in-car-experiences-java-001[]
    return MyApp
