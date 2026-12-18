# Python twin of background-transfer.
from java.com.codename1.io import BackgroundTransfer, FileSystemStorage, Log


class _DownloadListener(BackgroundTransfer.Listener):
    def onProgress(self, t, done, total):
        Log.p("Downloaded " + str(done) + " of " + str(total))

    def onComplete(self, t, success, status):
        Log.p("Finished: " + str(success) + ", HTTP " + str(status))


def start_download():
    # tag::background-transfer[]
    dest = FileSystemStorage.getInstance().getAppHomePath() + "episode.mp3"
    BackgroundTransfer.download("https://example.com/episode.mp3", dest,
                                _DownloadListener())
    # end::background-transfer[]
