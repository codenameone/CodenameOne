from java.com.codename1.ui import Label

calls = []


class Loud(Label):
    def calcPreferredSize(self):
        calls.append("loud")
        return super().calcPreferredSize()
