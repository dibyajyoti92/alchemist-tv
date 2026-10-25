package com.gathin.tvhome;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

/**
 * Talks to a throwaway server on 127.0.0.1. It is a bare ServerSocket because the Android unit-test classpath
 * (android.jar) does not expose the JDK's com.sun.net.httpserver.
 */
public class HttpTest {
    private ServerSocket server;
    private String base;

    @Before public void start() throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getLoopbackAddress());
        base = "http://127.0.0.1:" + server.getLocalPort();
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    answer(s);
                } catch (IOException ignored) {
                    // closed by stop(), or the client hung up early
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @After public void stop() throws IOException {
        server.close();
    }

    /** /ok echoes the apikey header, /missing is a 404, /form answers 428 echoing the posted body, anything else is 2048 bytes. */
    private static void answer(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String path = in.readLine().split(" ")[1];
        String apikey = "";
        int length = 0;
        for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
            if (line.toLowerCase().startsWith("apikey:")) apikey = line.substring(7).trim();
            if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
        }
        char[] posted = new char[length];
        for (int n = 0; n < length; ) n += in.read(posted, n, length - n);
        int code = 200;
        byte[] body = new byte[2048];
        if (path.equals("/ok")) body = apikey.getBytes(StandardCharsets.UTF_8);
        else if (path.equals("/missing")) code = 404;
        else if (path.equals("/form")) {
            code = 428;
            body = ("{\"error\":\"authorization_pending\",\"got\":\"" + new String(posted) + "\"}").getBytes(StandardCharsets.UTF_8);
        }
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 " + code + " X\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    @Test public void returnsBodyAndSendsHeaders() throws IOException {
        byte[] body = Http.get(base + "/ok", Collections.singletonMap("apikey", "k"), 2000, 1024);
        assertEquals("k", new String(body, StandardCharsets.UTF_8));
    }

    @Test(expected = IOException.class) public void throwsOnNon2xx() throws IOException {
        Http.get(base + "/missing", Collections.emptyMap(), 2000, 1024);
    }

    @Test public void postFormReturnsErrorBodies() throws IOException {
        java.util.Map<String, String> form = new java.util.LinkedHashMap<>();
        form.put("a", "1");
        form.put("b", "x y");
        String body = Http.postForm(base + "/form", form, 2000, 1024);
        assertEquals("{\"error\":\"authorization_pending\",\"got\":\"a=1&b=x+y\"}", body);
    }

    @Test(expected = IOException.class) public void throwsWhenBodyTooBig() throws IOException {
        Http.get(base + "/big", Collections.emptyMap(), 2000, 1024);
    }
}
