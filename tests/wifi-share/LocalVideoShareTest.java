package com.drishya.player;

import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class LocalVideoShareTest {
    private static HttpURLConnection connection(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(500);
        c.setReadTimeout(2000);
        c.setRequestMethod(method);
        return c;
    }
    private static void require(boolean okay, String issue) {
        if (!okay) throw new AssertionError(issue);
    }
    private static void denied(String url, String method) throws Exception {
        HttpURLConnection c = connection(url, method);
        try {
            require(c.getResponseCode() == 404, "unexpected route accepted");
        } finally {
            c.disconnect();
        }
    }
    private static void closed(String url) throws Exception {
        HttpURLConnection c = connection(url, "GET");
        try {
            c.getResponseCode();
            throw new AssertionError("closed server remained reachable");
        } catch (ConnectException expected) {
            // The listener was closed as expected.
        } finally {
            c.disconnect();
        }
    }
    public static void main(String[] args) throws Exception {
        Path fixture = Path.of(args[0]);
        byte[] bytes = Files.readAllBytes(fixture);
        AtomicInteger openCount = new AtomicInteger();
        Inet4Address host = (Inet4Address) InetAddress.getByName("127.0.0.1");
        require(LocalVideoShareServer.inSubnet(host, InetAddress.getByName("127.0.0.2"), 24), "peer subnet rejected");
        require(!LocalVideoShareServer.inSubnet(host, InetAddress.getByName("127.0.1.2"), 24), "off-subnet peer accepted");
        Inet4Address lan = (Inet4Address) InetAddress.getByName("192.168.88.251");
        require(LocalVideoShareServer.inSubnet(lan, InetAddress.getByName("192.168.88.250"), 30), "partial prefix rejected");
        require(!LocalVideoShareServer.inSubnet(lan, InetAddress.getByName("192.168.88.247"), 30), "wrong partial prefix accepted");

        String actual;
        try (LocalVideoShareServer server = new LocalVideoShareServer(host, 8, "local\r\n\"-వీడియో.mp4",
                bytes.length, 30_000, () -> {
                    openCount.incrementAndGet();
                    return Files.newInputStream(fixture);
                }, () -> {})) {
            actual = server.url();
            String base = actual.substring(0, actual.indexOf("/v/"));
            denied(base + "/", "GET");
            denied(base + "/v/not-the-correct-code", "GET");
            denied(actual + "?path=other.mp4", "GET");
            denied(actual, "POST");
            HttpURLConnection head = connection(actual, "HEAD");
            require(head.getResponseCode() == 200, "authorized HEAD failed");
            require(head.getContentLengthLong() == bytes.length, "Content-Length wrong");
            require(head.getHeaderField("Content-Disposition").startsWith("attachment;"), "file not forced download");
            require(head.getHeaderField("Content-Disposition").contains("filename*=UTF-8''"), "Unicode name missing");
            require(head.getHeaderField("Content-Disposition").indexOf('\n') < 0, "unsafe filename");
            head.disconnect();
            require(openCount.get() == 0, "HEAD/rejected path opened source");
            HttpURLConnection get = connection(actual, "GET");
            try (InputStream stream = get.getInputStream()) {
                require(Arrays.equals(bytes, stream.readAllBytes()), "download changed original bytes");
            }
            get.disconnect();
            require(openCount.get() == 1, "incorrect number of source opens");
        }
        closed(actual);

        CountDownLatch expiry = new CountDownLatch(1);
        String expiring;
        try (LocalVideoShareServer server = new LocalVideoShareServer(host, 8, "small.mp4", bytes.length, 400,
                () -> Files.newInputStream(fixture), expiry::countDown)) {
            expiring = server.url();
            require(expiry.await(3, TimeUnit.SECONDS), "expiry callback not invoked");
            closed(expiring);
        }
        System.out.println("NEX_WIFI_SHARE_PASS: actual original-video transfer, local subnet, one selected file, invalid routes, HEAD, expiry and stop");
    }
}
