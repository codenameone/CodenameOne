/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.testing;

import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.ui.Display;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/// Runs the test cases from the test build of the app, notice that this class
/// is abstract since device/app specific code can exist in the implementation
public abstract class DeviceRunner {
    private static final int VERSION = 1;
    private int failedTests;
    private int passedTests;

    /// Run all the test cases
    public void runTests() {
        failedTests = 0;
        passedTests = 0;
        Log.p("-----STARTING TESTS-----");
        InputStream is = null; //NOPMD CloseResource
        DataInputStream di = null; //NOPMD CloseResource
        try {
            is = DeviceRunner.class.getResourceAsStream("/tests.dat");

            if (is == null) {
                is = Display.getInstance().getResourceAsStream(null, "/tests.dat");
            }

            if (is == null) {
                Log.p("Test data not found in the file, make sure the ant task was executed in full");
                System.exit(2);
                return;
            }
            di = new DataInputStream(is);
            int version = di.readInt();
            if (version > VERSION) {
                Log.p("Tests were built with a new version of Codename One and can't be executed with this runner");
                System.exit(4);
                return;
            }

            String[] tests = new String[di.readInt()]; // NOPMD InputSizedArray - the list of tests in the app itself
            for (int iter = 0; iter < tests.length; iter++) {
                tests[iter] = di.readUTF();
            }
            Util.cleanup(di);

            for (String test : tests) {
                runTest(test);
            }
        } catch (IOException err) {
            TestReporting.getInstance().logException(err);
        } finally {
            Util.cleanup(is);
            Util.cleanup(di);
        }
        TestReporting.getInstance().testExecutionFinished(getClass().getName());
        if (failedTests > 0) {
            Log.p("Test execution finished, some failed tests occurred. Passed: " + passedTests + " tests. Failed: " + failedTests + " tests.");
        } else {
            Log.p("All tests passed. Total " + passedTests + " tests passed");
        }
        Log.p("-----FINISHED TESTS-----");
    }

    /// This method starts a new application instance
    protected abstract void startApplicationInstance();

    /// This method should cleanup the application so the next test case can run on a clean
    /// application instance
    protected abstract void stopApplicationInstance();

    /// Runs the given test case
    ///
    /// #### Parameters
    ///
    /// - `testClassName`: the class name of the test case
    // The test runner receives the unit test class as a String (it is the
    // entry point invoked from the device-side test bootstrap), so loading
    // it by name is the whole point of the method.
    @SuppressWarnings("BanClassForName")
    public void runTest(String testClassName) {
        try {
            // ParparVM's ReachabilityCull (FOR_NAME_SITES) keeps only UnitTest
            // implementations for this forName.
            final UnitTest t = (UnitTest) Class.forName(testClassName).newInstance();
            try {
                TestReporting.getInstance().startingTestCase(t.getClass().getName());
                startApplicationInstance();
                class RunTestImpl implements Runnable {
                    boolean result;

                    @Override
                    public void run() {
                        try {
                            t.prepare();
                            result = t.runTest();
                            if (result) {
                                passedTests++;
                            } else {
                                failedTests++;
                            }
                            t.cleanup();
                        } catch (Throwable err) {
                            failedTests++;
                            TestReporting.getInstance().logException(err);
                            TestReporting.getInstance().finishedTestCase(t.getClass().getName(), false);
                        }
                    }
                }
                RunTestImpl runTest = new RunTestImpl();
                if (t.shouldExecuteOnEDT() && !CN.isEdt()) {
                    CN.callSeriallyAndWait(runTest);
                } else if (!t.shouldExecuteOnEDT() && CN.isEdt()) {
                    CN.invokeAndBlock(runTest);
                } else {
                    runTest.run();
                }
                stopApplicationInstance();
                TestReporting.getInstance().finishedTestCase(t.getClass().getName(), runTest.result);
            } catch (Throwable err) {
                failedTests++;
                TestReporting.getInstance().logException(err);
                TestReporting.getInstance().finishedTestCase(t.getClass().getName(), false);
            }
        } catch (Throwable t) {
            TestReporting.getInstance().logMessage("Failed to create instance of " + testClassName);
            TestReporting.getInstance().logMessage("Verify the class is public and doesn't have a specialized constructor");
            TestReporting.getInstance().logException(t);
        }
    }


}
