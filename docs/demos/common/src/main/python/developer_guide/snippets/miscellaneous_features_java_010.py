# Python twin of miscellaneous-features-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::miscellaneous-features-java-010[]
    def ensureLocationUsageDescription():
        # Both calls only work in the simulator, and setProjectBuildHint throws
        # anywhere else -- so this belongs behind an isSimulator() check, run
        # once during development rather than on every launch.
        if not Display.getInstance().isSimulator():
            return

        hints = Display.getInstance().getProjectBuildHints()
        if hints is None:
            # No codename1_settings.properties beside the running project, or
            # it could not be read. Nothing to check against, and nothing to
            # write into.
            return

        description = hints.get("ios.locationUsageDescription")
        if description is None or len(description) == 0:
            Display.getInstance().setProjectBuildHint("ios.locationUsageDescription",
                    "Used to show nearby results on the map")
    # end::miscellaneous-features-java-010[]
