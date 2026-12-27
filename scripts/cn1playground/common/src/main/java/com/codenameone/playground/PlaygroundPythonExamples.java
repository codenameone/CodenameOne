/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.playground;

/** The Python editions of the samples in {@link PlaygroundExamples}, by the same titles. */
final class PlaygroundPythonExamples {
    static final String WELCOME = """
            from java.com.codename1.ui import (Form, Button, CheckBox, Dialog,
                                               FontImage, Label, TextField)
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import (FloatingActionButton,
                                                       SpanLabel, Switch)

            form = Form("Welcome", BoxLayout.y())
            form.add(SpanLabel(
                "This is Python on the Codename One API. Flip between iOS and "
                "Android with the device toggle above."))

            name = TextField("", "Your name")
            greeting = Label("Hello!")


            def greet(event):
                who = name.getText().strip() or "World"
                greeting.setText(f"Hello, {who}!")
                form.revalidate()


            button = Button("Greet")
            button.setUIID("RaisedButton")
            button.addActionListener(greet)
            form.addAll(name, button, greeting)

            wifi = Switch()
            wifi.setValue(True)
            form.add(BoxLayout.encloseX(Label("Wi-Fi"), Label(" "), wifi))

            subscribe = CheckBox("Subscribe")
            subscribe.setSelected(True)
            form.add(subscribe)

            fab = FloatingActionButton.createFAB(FontImage.MATERIAL_ADD)
            fab.bindFabToContainer(form.getContentPane())
            fab.addActionListener(lambda e: Dialog.show("FAB", "Tapped!", "OK", None))

            form.show()
            print("Preview built successfully")
            """;

    static final String HELLO_WORLD = """
            from java.com.codename1.ui import Container, Label
            from java.com.codename1.ui.layouts import BoxLayout

            root = Container(BoxLayout.y())
            root.add(Label("Hello, World!"))
            """;

    static final String LIFECYCLE = """
            from java.com.codename1.ui import Button, Form, Label
            from java.com.codename1.ui.layouts import BoxLayout


            class DemoApp:
                def __init__(self):
                    self.taps = 0
                    self.status = Label("Ready")

                def tapped(self, event):
                    self.taps += 1
                    self.status.setText(f"Tapped {self.taps} time{'' if self.taps == 1 else 's'}")
                    self.status.getParent().revalidate()

                def show(self):
                    form = Form("Lifecycle Demo", BoxLayout.y())
                    button = Button("Tap me")
                    button.addActionListener(self.tapped)
                    form.addAll(Label("start() runs when the app starts."), button, self.status)
                    form.show()


            def start():
                DemoApp().show()
            """;

    static final String DATE_PICKER = """
            from java.com.codename1.ui import Container, Display, Label
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.ui.spinner import Picker

            root = Container(BoxLayout.y())
            picker = Picker()
            picker.setType(Display.PICKER_TYPE_DATE)
            root.add(Label("Pick a date:"))
            root.add(picker)
            """;

    static final String MENU_LIST = """
            from java.com.codename1.ui import Dialog, FontImage, Form
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import MultiButton

            rows = [
                ("Inbox", "12 unread", FontImage.MATERIAL_INBOX),
                ("Starred", "Starred messages", FontImage.MATERIAL_STAR),
                ("Archive", "Older threads", FontImage.MATERIAL_ARCHIVE),
                ("Snoozed", "Snoozed for later", FontImage.MATERIAL_SNOOZE),
                ("Folders", "Shared with the team", FontImage.MATERIAL_FOLDER),
                ("Settings", "Account & preferences", FontImage.MATERIAL_SETTINGS),
            ]

            form = Form("Menu", BoxLayout.y())
            for title, subtitle, icon in rows:
                row = MultiButton(title)
                row.setTextLine2(subtitle)
                row.setMaterialIcon(icon, 5)
                row.addActionListener(
                    lambda e, t=title, s=subtitle: Dialog.show(t, s, "OK", None))
                form.add(row)
            form.show()
            print(f"{len(rows)} rows")
            """;

    static final String PROFILE_FORM = """
            from java.com.codename1.ui import (Button, CheckBox, Dialog, FontImage,
                                               Form, TextArea, TextField)
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import SpanLabel

            form = Form("Profile", BoxLayout.y())
            form.add(SpanLabel(
                "Modern theme inputs adapt automatically to the active device skin."))

            fields = {
                "Name": TextField("Ada Lovelace", "Name"),
                "Title": TextField("Mathematician", "Title"),
                "Email": TextField("ada@analytical.engine", "Email"),
            }
            for field in fields.values():
                form.add(field)
            form.add(TextArea("First programmer; worked with Babbage.", 3, 30))

            notify = CheckBox("Email me about updates")
            notify.setSelected(True)
            form.add(notify)


            def save_profile(event):
                missing = [label for label, f in fields.items() if not f.getText().strip()]
                if missing:
                    Dialog.show("Missing", ", ".join(missing), "OK", None)
                else:
                    Dialog.show("Saved", "Profile updated.", "OK", None)


            save = Button("Save")
            save.setUIID("RaisedButton")
            FontImage.setMaterialIcon(save, FontImage.MATERIAL_SAVE)
            save.addActionListener(save_profile)
            form.add(save)
            form.show()
            """;

    static final String TABS = """
            from java.com.codename1.ui import (Button, FontImage, Form, Label, Tabs,
                                               TextField)
            from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
            from java.com.codename1.components import SpanLabel

            # The theme decides where tabs go: a floating bar at the bottom on
            # iOS, a strip with an underline at the top on Android.
            form = Form("Tabs", BorderLayout())
            tabs = Tabs()
            tabs.addTab("Home", FontImage.MATERIAL_HOME, 4, BoxLayout.encloseY(
                SpanLabel("Latest activity"),
                Label("3 new notifications"),
                Button("Open inbox")))
            tabs.addTab("Search", FontImage.MATERIAL_SEARCH, 4, BoxLayout.encloseY(
                TextField("", "Search anything"),
                SpanLabel("Results appear here")))
            tabs.addTab("Profile", FontImage.MATERIAL_PERSON, 4, BoxLayout.encloseY(
                Label("Ada Lovelace"),
                Label("ada@analytical.engine"),
                Button("Sign out")))
            form.add(BorderLayout.CENTER, tabs)
            form.show()
            """;

    static final String REST = """
            from java.com.codename1.io.rest import Rest
            from java.com.codename1.ui import Button, Container, FontImage
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import SpanLabel

            # In a browser the server has to allow this page's origin (CORS).
            root = Container(BoxLayout.y())
            root.setScrollableY(True)
            output = SpanLabel("Tap load to fetch XML as text.")


            def show(response):
                text = response.getResponseData()
                output.setText(text[:280] + "..." if text else "No data")
                root.revalidate()


            load = Button("Load codenameone.com")
            FontImage.setMaterialIcon(load, FontImage.MATERIAL_CLOUD_DOWNLOAD)
            load.addActionListener(
                lambda e: Rest.get("https://www.codenameone.com/feed.xml").fetchAsString(show))
            root.addAll(load, output)
            """;

    static final String CLIPBOARD = """
            from java.com.codename1.ui import (Button, Container, Display, FontImage,
                                               Label, TextField)
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import SpanLabel

            root = Container(BoxLayout.y())
            root.setScrollableY(True)
            root.add(SpanLabel("Type something, tap Copy, then paste it into another app."))
            text = TextField("https://www.codenameone.com", "Text to copy")
            status = Label("Ready")


            def report(message):
                status.setText(message)
                root.revalidate()


            def copy_text(event):
                Display.getInstance().copyToClipboard(text.getText())
                report(f"Copied: {text.getText()}")


            def read_back(event):
                report(f"Clipboard: {Display.getInstance().getPasteDataFromClipboard()}")


            copy = Button("Copy to Clipboard")
            FontImage.setMaterialIcon(copy, FontImage.MATERIAL_CONTENT_COPY)
            copy.addActionListener(copy_text)
            paste = Button("Read Back")
            FontImage.setMaterialIcon(paste, FontImage.MATERIAL_CONTENT_PASTE)
            paste.addActionListener(read_back)
            root.addAll(text, copy, paste, status)
            """;

    static final String BOUNCING_BALLS = """
            from java.com.codename1.ui import Form
            from java.com.codename1.ui.layouts import BorderLayout
            from java.com.codename1.ui.util import UITimer
            from java.com.codenameone.playground import GameScripting


            class Ball:
                def __init__(self, x: float, y: float, vx: float, color: int):
                    self.x = x
                    self.y = y
                    self.vx = vx
                    self.vy = 0.0
                    self.color = color

                def step(self, width, height):
                    self.vy += 0.45
                    self.x += self.vx
                    self.y += self.vy
                    if self.x < 16 or self.x > width - 16:
                        self.x = min(max(self.x, 16), max(16, width - 16))
                        self.vx = -self.vx
                    if self.y > height - 16:
                        self.y = max(16, height - 16)
                        self.vy = -abs(self.vy) * 0.78


            colors = [0x5fd0d6, 0xf2b134, 0xe8615f, 0x9b8cf2, 0x6fcf6b, 0xf28cc8, 0x7aa7ff]
            balls = [Ball(40 + 38 * i, 40 + 30 * (i % 3), 2.4 if i % 2 else -2.2, c)
                     for i, c in enumerate(colors)]


            def draw(g):
                g.setColor(0x10182a)
                g.fillRect(0, 0, view.getWidth(), view.getHeight())
                for ball in balls:
                    g.setColor(ball.color)
                    g.fillArc(int(ball.x) - 16, int(ball.y) - 16, 32, 32, 0, 360)


            def tick():
                for ball in balls:
                    ball.step(view.getWidth(), view.getHeight())
                view.repaint()


            view = GameScripting.canvas(320, 480, draw)
            form = Form("Bouncing Balls", BorderLayout())
            form.add(BorderLayout.CENTER, view)
            UITimer.timer(16, True, form, tick)
            form.show()
            """;

    static final String DATA = """
            import json
            from collections import Counter

            from java.com.codename1.ui import Form, Label
            from java.com.codename1.ui.layouts import BoxLayout
            from java.com.codename1.components import MultiButton

            # The standard library works as it does anywhere else.
            orders = json.loads(\"\"\"
            [
              {"city": "Lisbon", "total": 31.5}, {"city": "Osaka", "total": 12.0},
              {"city": "Lisbon", "total": 18.25}, {"city": "Quito", "total": 44.0},
              {"city": "Osaka", "total": 27.75}, {"city": "Lisbon", "total": 9.0}
            ]
            \"\"\")

            count = Counter(o["city"] for o in orders)
            total = {city: sum(o["total"] for o in orders if o["city"] == city)
                     for city in count}

            form = Form("Orders", BoxLayout.y())
            for city, n in count.most_common():
                row = MultiButton(city)
                row.setTextLine2(f"{n} orders, {total[city]:.2f} in total")
                form.add(row)
            form.add(Label(f"{len(orders)} orders from {len(count)} cities"))
            form.show()
            """;

    private PlaygroundPythonExamples() {
    }
}
