# Screen goldens

`OfficeScreensTest` (in `common`) paints the suite's screens in the simulator and
holds each capture against the PNG of the same name here. A screen with no golden
passes and is only captured.

To add or refresh one, take the capture from the `office-app-tests` artifact of a CI
run (`common/target/screens`), look at it, and commit it here. The goldens come from
CI's Linux runners because each system draws text a little differently.
