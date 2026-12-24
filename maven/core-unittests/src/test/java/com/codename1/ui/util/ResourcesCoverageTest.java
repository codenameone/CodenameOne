package com.codename1.ui.util;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Hashtable;
import com.codename1.ui.Display;
import static com.codename1.testing.TestUtils.*;

public class ResourcesCoverageTest extends UITestBase {

    @FormTest
    public void testMediaRule() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(1);
        dos.writeByte(0xF2);
        dos.writeUTF("myTheme");

        dos.writeShort(2);

        dos.writeUTF("@dummyKey");
        dos.writeUTF("dummyValue");

        String platform = Display.getInstance().getPlatformName();
        // Suffix "Color" is important so Resources knows to read an int.
        dos.writeUTF("platform-" + platform + "-myKeyColor");
        dos.writeInt(0x00FF00);

        dos.close();

        Resources res = Resources.open(new ByteArrayInputStream(baos.toByteArray()), 160);
        Hashtable theme = res.getTheme("myTheme");

        assertTrue(theme.containsKey("myKeyColor"));
    }

    // a theme sizing the default font, read where native font names are not supported
    // (the headless CSS compiler merging an earlier theme) dereferenced the null font
    @FormTest
    public void testDefaultFontSizeWithoutNativeFonts() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(1);
        dos.writeByte(0xF2);
        dos.writeUTF("sized");
        dos.writeShort(3);
        dos.writeUTF("@defaultFontSizeInt");
        dos.writeUTF("14");
        dos.writeUTF("@defaultTabletFontSizeInt");
        dos.writeUTF("16");
        dos.writeUTF("@defaultDesktopFontSizeInt");
        dos.writeUTF("13");
        dos.close();

        com.codename1.ui.Font before = com.codename1.ui.Font.getDefaultFont();
        implementation.setNativeFontSchemeSupported(false);
        try {
            Resources res = Resources.open(new ByteArrayInputStream(baos.toByteArray()), 160);
            assertTrue("14".equals(res.getTheme("sized").get("@defaultFontSizeInt")), "the constant is read");
            assertSame(before, com.codename1.ui.Font.getDefaultFont(), "the default font is kept");
        } finally {
            implementation.setNativeFontSchemeSupported(true);
        }
    }
}
