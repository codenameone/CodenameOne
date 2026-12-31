#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Bugs to plant in real sources: (rule, file, text there now, text with the bug).

A fixture shows that a rule finds its bug in ten lines written for it. This shows that it finds
the bug where it was, among everything else in that file. Most rows undo a fix. When the text of
a row is no longer in its file the run fails: point the row at the code as it is now. Every place that has the text is
changed. ADD puts the bug in at the end of the class.
"""

ADD = None

C = "CodenameOne/src/com/codename1/"
B = "vm/backend/src/com/codename1/backend/"

MUTATIONS = [
    ("RangeCheckOverflow", C + "io/grpc/ProtoReader.java", "if (n > limit - pos) {", "if (pos + n > limit) {"),
    ("RangeCheckOverflow", B + "mongo/Bson.java", "if (n < 0 || n > limit - at)", "if (n < 0 || at + n > limit)"),
    ("GenericWeakReference", C + "ui/EncodedImage.java", ADD, "    private java.lang.ref.WeakReference<Object> planted;"),
    ("StringGrowthInLoop", C + "script/Json.java", ADD,
     "    static String planted(java.util.List<String> all) {\n        String out = \"\";\n"
     "        for (String s : all) {\n            out += s;\n        }\n        return out;\n    }"),
    ("RestoreOutsideFinally", C + "components/Switch.java",
     "        } finally {\n            // A listener that throws must not leave the switch locked.\n"
     "            animationLock = orig;\n        }\n",
     "        } catch (IllegalStateException ex) {\n            repaint();\n        }\n        animationLock = orig;\n"),
    ("RestoreOutsideFinally", B + "image/RasterGraphics.java",
     "        try {\n            fill(RasterPath.rect(x, y, w, h));\n        } finally {\n            paint = saved;\n        }\n",
     "        fill(RasterPath.rect(x, y, w, h));\n        paint = saved;\n"),
    ("StaleAfterCallback", C + "components/Switch.java", ADD,
     "    void planted() {\n        Image shown = thumbOnImage;\n        fireChangeEvent();\n        shown.getWidth();\n    }\n"
     "    void plantedOther(Image i) {\n        thumbOnImage = i;\n    }"),
    ("IgnoredOutcome", "scripts/guibuilder/javase/src/desktop/java/com/codename1/guibuilder/CodenameOneGUIBuilderStub.java",
     "if (!latch.await(1, java.util.concurrent.TimeUnit.SECONDS)) "
     "throw new AssertionError(\"EDT did not return designer state\");",
     "latch.await(1, java.util.concurrent.TimeUnit.SECONDS);"),
    ("IgnoredOutcome", "vm/backend/src/com/codename1/cli/LiveRegion.java", ADD,
     "    void planted() {\n        acquire(false);\n    }"),
    ("UnboundedRecursion", C + "crypto/encoding/Rlp.java", "if (depth > MAX_DEPTH) {", "if (d == null) {"),
    ("UnboundedRecursion", C + "script/Json.java", " || nest >= Ops.MAX_NEST", ""),
    ("SecretFollowsRedirect", C + "art/FigmaClient.java", "                r.setFollowRedirects(false);\n", ""),
    ("SecretFollowsRedirect", "maven/build-engine/src/main/java/com/codename1/maven/CodenameOneLogin.java", ADD,
     "    static void planted(java.net.HttpURLConnection c, String apiKey) {\n"
     "        c.setRequestProperty(\"X-Api-Key\", apiKey);\n    }"),
    ("LateCallback", C + "calendar/OidcCalendarTokenProvider.java", "tokens == current;", "fresh != null;"),
    ("LateCallback", "scripts/pulse/common/src/main/java/com/codenameone/examples/pulse/health/Workouts.java",
     "if (recordingClass == null || mine != starts) {", "if (session == null) {"),
    ("LateCallback", "scripts/bazaar/common/src/main/java/com/codenameone/examples/bazaar/merchant/PipelinePane.java",
     "if (mine != asked) {", "if (cols == null) {"),
    ("LateCallback", "scripts/bazaar/common/src/main/java/com/codenameone/examples/bazaar/merchant/RtcMedia.java",
     "if (released) {", "if (media == null) {"),
    ("LateCallback", "scripts/guibuilder/common/src/main/java/com/codename1/guibuilder/CodenameOneGUIBuilder.java",
     "if (value == null || revision != cssEditRevision || activeCodeEditor != editor) return;",
     "if (value == null) return;"),
    ("LateCallback", C + "components/ToastBar.java", "if (timer == mine) {", "if (timer != null) {"),
    ("LateCallback", "Ports/Android/src/com/codename1/impl/android/AndroidNfc.java", "if (pendingRead != timed) {",
     "if (pendingRead == null) {"),
    ("LateCallback", "scripts/app-advisor/common/src/main/java/com/codename1/appadvisor/AppAdvisor.java",
     "if (mine < shown) {", "if (answer == null) {"),
    ("LateCallback", "scripts/db-studio/common/src/main/java/com/codename1/dbstudio/DbStudio.java",
     "if (mine < answered) {", "if (answer == null) {"),
    ("CloseSkipped", "Ports/iOSPort/src/com/codename1/impl/ios/IOSImplementation.java",
     "                    try {\n                        fos.flush();\n                    } finally {\n"
     "                        fos.close();\n                    }\n",
     "                    fos.flush();\n                    fos.close();\n"),
    ("InputSizedArray", "scripts/brickyard/shared/src/main/java/com/codenameone/examples/brickyard/rbx/place/Attributes.java",
     "                b.need(k, 20);\n", ""),
    ("InputSizedArray", C + "impl/pdf/CffFont.java", ADD,
     "    static byte[] planted(java.io.DataInputStream in) throws java.io.IOException {\n"
     "        int n = in.readInt();\n        return new byte[n];\n    }"),
]
