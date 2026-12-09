package com.codename1.backend.test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcResultMatchers.content;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class MockMvcStreamTest {

    @Test
    void aStreamedBodyIsWhatTheTestReads() throws Exception {
        // A streamed response carried an empty body here, so an assertion on its content
        // failed for a handler that was right, and whatever its writer releases once it
        // has run (an admission permit) was never released.
        final AtomicBoolean released = new AtomicBoolean();
        Backend backend = Backend.builder(Config.of(new Properties(), "dev")).quiet().port(0)
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        return HttpServer.Response.stream(200, "application/octet-stream",
                                output -> {
                                    try {
                                        output.write(new byte[]{1, 2});
                                    } finally {
                                        released.set(true);
                                    }
                                });
                    }
                }).start();
        try {
            new MockMvc(backend).perform(get("/artifact"))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(new byte[]{1, 2}));
            assertTrue(released.get(), "the writer ran to completion");
        } finally {
            backend.stop();
        }
    }

    @Test
    void aRequestComesFromLoopbackAsSpringsMockReports() throws Exception {
        // No peer at all made getRemoteAddress() null, so an application keying a rate
        // limit or a trusted-proxy check on it put every test request in one bucket.
        Backend backend = Backend.builder(Config.of(new Properties(), "dev")).quiet().port(0)
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        return HttpServer.Response.text(200, String.valueOf(request.getRemoteAddress()));
                    }
                }).start();
        try {
            new MockMvc(backend).perform(get("/who"))
                    .andExpect(status().isOk())
                    .andExpect(content().string("127.0.0.1"));
        } finally {
            backend.stop();
        }
    }
}
