package com.demo;

import com.codename1.backend.security.pki.Pkcs12;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;

/// Reads each PKCS#12 file given -- DER, BER (indefinite lengths, chunked
/// strings) as Windows and old JDKs export, legacy RC2/3DES as macOS Keychain
/// exports -- with the password `test`, and checks a wrong password is refused.
public class P12Check {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        for (String file : args) {
            byte[] data = read(file);
            try {
                Pkcs12 p = Pkcs12.decode(data, "test");
                boolean ok = p.getPrivateKey() != null && !p.getCertificates().isEmpty();
                System.out.println((ok ? "OK   " : "FAIL ") + file + ": "
                        + p.getCertificates().get(0).getSubject());
                if (!ok) {
                    failures++;
                }
            } catch (Exception e) {
                System.out.println("FAIL " + file + ": " + e);
                failures++;
            }
            try {
                Pkcs12.decode(data, "wrong");
                System.out.println("FAIL " + file + ": wrong password accepted");
                failures++;
            } catch (Exception expected) {
                // refused, as it must be
            }
        }
        System.out.println(failures == 0 ? "P12CHECK PASS" : "P12CHECK FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static byte[] read(String file) throws Exception {
        InputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }
}
