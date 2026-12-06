package com.drishya.player;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Foreground LAN download for exactly one selected local video. No upload or directory routes. */
final class LocalVideoShareServer implements Closeable {
    interface Source { InputStream open() throws IOException; }

    private static final int HEADER_LIMIT = 8192;
    private static final byte[] OK = "200 OK".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NOT_FOUND = "404 Not Found".getBytes(StandardCharsets.US_ASCII);
    private final Inet4Address address;
    private final int prefix;
    private final ServerSocket listener;
    private final ScheduledExecutorService expiryTimer;
    private final byte[] requestPath;
    private final Source source;
    private final String disposition;
    private final long length;
    private final long deadlineNanos;
    private volatile boolean closed;
    private Socket active;

    LocalVideoShareServer(Inet4Address address, int prefix, String filename, long length,
                          long lifetimeMillis, Source source, Runnable onExpired) throws IOException {
        if (prefix < 1 || prefix > 32 || lifetimeMillis < 1) {
            throw new IllegalArgumentException("Invalid local address prefix or expiry");
        }
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        this.requestPath = ("/v/" + Base64.getUrlEncoder().withoutPadding().encodeToString(random))
                .getBytes(StandardCharsets.US_ASCII);
        this.address = address;
        this.prefix = prefix;
        this.source = source;
        this.length = length;
        this.disposition = contentDisposition(filename);
        this.deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(lifetimeMillis);
        listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress(address, 0), 3);
        } catch (IOException | RuntimeException e) {
            closeQuietly(listener);
            throw e;
        }
        expiryTimer = Executors.newSingleThreadScheduledExecutor();
        expiryTimer.schedule(() -> {
            close();
            onExpired.run();
        }, lifetimeMillis, TimeUnit.MILLISECONDS);
        new Thread(this::serve, "NexPlay-local-video").start();
    }

    String url() {
        return "http://" + address.getHostAddress() + ":" + listener.getLocalPort()
                + new String(requestPath, StandardCharsets.US_ASCII);
    }

    private void serve() {
        while (!closed) {
            final Socket next;
            try {
                next = listener.accept();
            } catch (IOException e) {
                return;
            }
            synchronized (this) {
                if (closed) {
                    closeQuietly(next);
                    return;
                }
                active = next;
            }
            try (Socket client = next) {
                if (!inSubnet(address, client.getInetAddress(), prefix)) continue;
                client.setSoTimeout(3500);
                handle(client);
            } catch (IOException ignored) {
                // A disconnected peer or inaccessible source must not stop the rest of the session.
            } finally {
                synchronized (this) {
                    active = null;
                }
            }
        }
    }

    private void handle(Socket socket) throws IOException {
        final long headerDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        InputStream request = new BufferedInputStream(socket.getInputStream());
        String headers = readHeaders(request, headerDeadline);
        if (headers == null || expired()) return;
        int lineEnd = headers.indexOf("\r\n");
        if (lineEnd < 0) return;
        String[] parts = headers.substring(0, lineEnd).split(" ", -1);
        OutputStream out = socket.getOutputStream();
        boolean head = parts.length == 3 && "HEAD".equals(parts[0]);
        boolean get = parts.length == 3 && "GET".equals(parts[0]);
        if (!(head || get)
                || !("HTTP/1.1".equals(parts[2]) || "HTTP/1.0".equals(parts[2]))
                || !MessageDigest.isEqual(requestPath, parts[1].getBytes(StandardCharsets.US_ASCII))) {
            sendHeaders(out, NOT_FOUND, "Content-Length: 0\r\n");
            return;
        }
        String content = "Content-Type: application/octet-stream\r\nContent-Disposition: "
                + disposition + "\r\nAccept-Ranges: none\r\n"
                + (length >= 0 ? "Content-Length: " + length + "\r\n" : "");
        if (head) {
            sendHeaders(out, OK, content);
            return;
        }
        try (InputStream video = source.open()) {
            if (video == null) {
                sendHeaders(out, NOT_FOUND, "Content-Length: 0\r\n");
                return;
            }
            sendHeaders(out, OK, content);
            byte[] buffer = new byte[128 * 1024];
            long left = length;
            while (!expired() && left != 0) {
                int count = video.read(buffer, 0, left < 0 ? buffer.length : (int) Math.min(left, buffer.length));
                if (count < 0) break;
                if (count == 0) continue;
                out.write(buffer, 0, count);
                if (left > 0) left -= count;
            }
            out.flush();
        }
    }

    private static void sendHeaders(OutputStream out, byte[] status, String headers) throws IOException {
        out.write("HTTP/1.1 ".getBytes(StandardCharsets.US_ASCII));
        out.write(status);
        out.write(("\r\nConnection: close\r\nCache-Control: no-store\r\n"
                + "Referrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"
                + headers + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private String readHeaders(InputStream in, long headerDeadline) throws IOException {
        StringBuilder result = new StringBuilder();
        int end = 0;
        String pattern = "\r\n\r\n";
        while (result.length() < HEADER_LIMIT && !expired() && System.nanoTime() < headerDeadline) {
            int b = in.read();
            if (b < 0) return null;
            result.append((char) b);
            end = b == pattern.charAt(end) ? end + 1 : (b == '\r' ? 1 : 0);
            if (end == pattern.length()) return result.toString();
        }
        return null;
    }

    private boolean expired() {
        return closed || System.nanoTime() >= deadlineNanos;
    }

    static boolean inSubnet(Inet4Address local, InetAddress remote, int prefix) {
        if (!(remote instanceof Inet4Address) || prefix < 1 || prefix > 32) return false;
        byte[] a = local.getAddress();
        byte[] b = remote.getAddress();
        for (int i = 0; i < prefix / 8; i++) if (a[i] != b[i]) return false;
        int tail = prefix % 8;
        return tail == 0 || ((a[prefix / 8] ^ b[prefix / 8]) & (255 << (8 - tail))) == 0;
    }

    static String contentDisposition(String filename) {
        // Treat filename as display data from MediaStore, never as a filesystem path or raw header.
        String clean = filename.replaceAll("[\\p{Cc}\\p{Cf}\\\\/]", "_").trim();
        if (clean.isEmpty() || clean.equals(".") || clean.equals("..")) clean = "NexPlay-video";
        if (clean.length() > 180) clean = clean.substring(0, 180);
        String fallback = clean.replaceAll("[^A-Za-z0-9 ._-]", "_");
        StringBuilder encoded = new StringBuilder();
        final String hex = "0123456789ABCDEF";
        for (byte v : clean.getBytes(StandardCharsets.UTF_8)) {
            int n = v & 255;
            if ((n >= 'A' && n <= 'Z') || (n >= 'a' && n <= 'z') || (n >= '0' && n <= '9')
                    || n == '-' || n == '.' || n == '_' || n == '~') {
                encoded.append((char) n);
            } else {
                encoded.append('%').append(hex.charAt(n >> 4)).append(hex.charAt(n & 15));
            }
        }
        return "attachment; filename=\"" + fallback + "\"; filename*=UTF-8''" + encoded;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        closeQuietly(listener);
        closeQuietly(active);
        expiryTimer.shutdownNow();
    }

    private static void closeQuietly(Closeable resource) {
        if (resource != null) try { resource.close(); } catch (IOException ignored) {}
    }
}
