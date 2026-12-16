# com.codename1.testing

Public API in `com.codename1.testing` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractTest | unit test, UI test, Espresso, XCTest, instrumentation test, test case | com.codename1.testing.AbstractTest | A unit test class that simplifies the process of writing test cases for Codename One. | references/testing-and-screenshots.md
com.codename1.testing |  | com.codename1.testing | This package contains everything necessary for unit tests, automation of tests and everything in between. | 
DeviceRunner |  | com.codename1.testing.DeviceRunner | Runs the test cases from the test build of the app, notice that this class is abstract since device/app specific code can exist in the implementation | 
TestReporting |  | com.codename1.testing.TestReporting | Test reports can be overriden to provide custom test reporting options you can replace the test reporter on the device by sending the build argument build.testReporter='com.x.MyTestReporterClass'. | 
TestRunnerComponent |  | com.codename1.testing.TestRunnerComponent | A UI component for running unit tests and displaying the results. | 
TestUtils | UI test helpers, click button in test, screenshot test, assertions | com.codename1.testing.TestUtils | Various utility classes to automate UI testing | references/testing-and-screenshots.md
UnitTest |  | com.codename1.testing.UnitTest | A Codename One unit test interface, you would normally like to derive from AbstractTest which is less verbose and contains many helper methods. | 
