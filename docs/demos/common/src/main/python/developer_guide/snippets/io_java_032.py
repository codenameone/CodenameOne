# Python twin of io-java-032 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import MultiButton
from java.com.codename1.io import JSONParser, Log
from java.com.codename1.ui import CN, Display, Form
from java.com.codename1.ui.layouts import BoxLayout
from java.java.io import InputStreamReader


def snippet():
    # tag::io-java-032[]
    hi = Form("JSON Parsing", BoxLayout(BoxLayout.Y_AXIS))
    json = JSONParser()
    try:
        r = InputStreamReader(CN.getResourceAsStream("/anapioficeandfire.json"), "UTF-8")
        try:
            data = json.parseJSON(r)
            content = data.get("root")  # <1>
            for obj in content:  # <2>
                url = obj.get("url")
                name = obj.get("name")
                titles = obj.get("titles")  # <3>
                if not name:
                    aliases = obj.get("aliases")
                    if aliases:
                        name = aliases.get(0)
                mb = MultiButton(name)
                if titles:
                    mb.setTextLine2(titles.get(0))
                mb.addActionListener(lambda e, url=url: Display.getInstance().execute(url))
                hi.add(mb)
        finally:
            r.close()
    except Exception as err:
        Log.e(err)
    hi.show()
    # end::io-java-032[]
