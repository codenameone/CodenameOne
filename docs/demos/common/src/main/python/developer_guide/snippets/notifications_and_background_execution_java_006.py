# Python twin of notifications-and-background-execution-java-006.
from java.com.codename1.share import SharedContent
from java.com.codename1.system import Lifecycle


# tag::notifications-and-background-execution-java-006[]
class MyApp(Lifecycle):
    def onReceivedSharedContent(self, content):
        for item in content.getItems():
            if item.getType() == SharedContent.TYPE_IMAGE:
                # your own import; the path is a FileSystemStorage path
                self.importImage(item.getFilePath())

    def importImage(self, path):
        # the application's own import; a stand-in here
        pass
# end::notifications-and-background-execution-java-006[]
