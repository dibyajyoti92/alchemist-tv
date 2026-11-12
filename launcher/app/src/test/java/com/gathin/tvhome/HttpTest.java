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

    /** /ok echoes the apikey header, /missing is a 404, anything else is 2048 bytes. */
    private static void answer(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String[] request = in.readLine().split(" ");
        String path = request[1];
        String apikey = "", type = "";
        int length = 0;
        for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
            String lower = line.toLowerCase();
            if (lower.startsWith("apikey:")) apikey = line.substring(7).trim();
            if (lower.startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
            if (lower.startsWith("content-type:")) type = line.substring(13).trim();
        }
        char[] sent = new char[length];
        int read = 0;
        while (read < length) read += in.read(sent, read, length - read);
        int code = 200;
        byte[] body = new byte[2048];
        if (path.equals("/ok")) body = apikey.getBytes(StandardCharsets.UTF_8);
        else if (path.equals("/echo")) body = (request[0] + " " + type + " " + new String(sent)).getBytes(StandardCharsets.UTF_8);
        else if (path.equals("/missing")) code = 404;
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

    @Test(expected = IOException.class) public void throwsWhenBodyTooBig() throws IOException {
        Http.get(base + "/big", Collections.emptyMap(), 2000, 1024);
    }

    @Test public void postSendsBodyAndType() throws IOException {
        byte[] body = Http.post(base + "/echo", Collections.emptyMap(), "a=1".getBytes(StandardCharsets.UTF_8),
                "application/x-www-form-urlencoded", 2000, 1024);
        assertEquals("POST application/x-www-form-urlencoded a=1", new String(body, StandardCharsets.UTF_8));
    }

    @Test(expected = IOException.class) public void postThrowsOnNon2xx() throws IOException {
        Http.post(base + "/missing", Collections.emptyMap(), new byte[0], "text/plain", 2000, 1024);
    }
}
