package com.demo;

import com.codename1.backend.Web;

/// Outbound HTTPS from a static binary built against Alpine, on a host that is
/// not Alpine. libcurl's compiled-in bundle (/etc/ssl/certs/ca-certificates.crt)
/// does not exist on Rocky or RHEL; the runtime must find the host's own bundle,
/// and must still REFUSE a server whose certificate does not verify.
public class CaCheck {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        for (String url : new String[] {"https://example.com/", "https://fcm.googleapis.com/"}) {
            try {
                Web.Result r = Web.get(url);
                System.out.println("OK " + url + " -> " + r.getStatus());
            } catch (Exception e) {
                System.out.println("FAIL " + url + ": " + e.getMessage());
                failures++;
            }
        }
        try {
            Web.get("https://self-signed.badssl.com/");
            System.out.println("FAIL self-signed certificate was accepted");
            failures++;
        } catch (Exception e) {
            System.out.println("OK self-signed refused: " + e.getMessage());
        }
        System.out.println(failures == 0 ? "CACHECK PASS" : "CACHECK FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
