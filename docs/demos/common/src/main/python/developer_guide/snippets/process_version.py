# Python twin of process-version.
from java.com.codename1.io import Log, ProcessBuilder
from java.java.io import ByteArrayOutputStream, IOException
from java.java.lang import String as JavaString, Thread
from java.java.util.concurrent import TimeUnit


def read_tool_version():
    # tag::process-version[]
    # Check isSupported() before enabling this action in your UI.
    def run():
        try:
            child = ProcessBuilder("my-tool", "--version").redirectErrorStream(True).start()
            output = ByteArrayOutputStream()

            def pump():
                try:
                    stream = child.getInputStream()
                    byte = stream.read()
                    while byte != -1:
                        output.write(byte)
                        byte = stream.read()
                except IOException as error:
                    # Closing the process also cancels an outstanding native read.
                    Log.e(error)

            reader = Thread(pump)
            reader.start()
            child.getOutputStream().close()  # No input; send EOF to the tool.
            if not child.waitFor(30, TimeUnit.SECONDS):
                child.destroyForcibly()
            child.waitFor()
            reader.join()
            version = JavaString(output.toByteArray(), "UTF-8")
            # Use Display.callSerially(...) for any UI update using version.
        except Exception as error:
            Log.e(error)

    Thread(run).start()
    # end::process-version[]
