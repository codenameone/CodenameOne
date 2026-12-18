# Python twin of io-java-162.
from java.com.codename1.io import Log
from java.com.codename1.properties import SQLMap
from java.com.codename1.ui import Display, Toolbar
from java.com.codename1.ui.plaf import UIManager


def snippet(theme, Contact):
    # tag::io-java-162[]
    db = None
    sm = None

    def init(context):
        nonlocal db, sm, theme
        theme = UIManager.initFirstTheme("/theme")
        Toolbar.setGlobalToolbar(True)
        Log.bindCrashProtection(True)

        try:
            c = Contact()
            db = Display.getInstance().openOrCreate("propertiesdemo.db")  # <1>
            sm = SQLMap.create(db)  # <2>
            sm.setPrimaryKeyAutoIncrement(c, c.id)  # <3>
            sm.createTable(c)  # <4>
        except OSError as err:
            Log.e(err)
    # end::io-java-162[]
