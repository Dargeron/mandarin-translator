package app.liveinterpreter;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** A Worker on this computer: just enough HTTP/1.1, with connections that stay open. */
final class FakeWorker implements AutoCloseable {
    interface Answer {
        /** Returns JSON, or an error status and an optional message. */
        String to(String query, byte[] body) throws Exception;
    }

    static final String CODE = "test-code-test-code-test-code";
    private final ServerSocket server;
    private volatile boolean closed;
    /** Every connection that was ever opened. */
    final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    final AtomicInteger requests = new AtomicInteger();
    final ConcurrentHashMap<String, Answer> answers = new ConcurrentHashMap<>();

    FakeWorker() throws IOException {
        this(0, Map.of());
    }

    /** The answers are there before the first request can arrive. */
    FakeWorker(int port, Map<String, Answer> known) throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 50);
        answers.put("/health", (query, body) -> "{\"version\":1,\"openai\":false,\"cloudflareWhisper\":true,\"gemma\":true}");
        answers.putAll(known);
        thread(() -> {
            while (true) {
                Socket socket = server.accept();
                connections.add(socket);
                // A connection can still get in while the server closes. It must not be answered.
                if (closed) socket.close();
                thread(() -> serve(socket));
            }
        });
    }

    private interface Work {
        void run() throws IOException;
    }

    private static void thread(Work work) {
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (IOException e) {
                // Closed.
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    int port() {
        return server.getLocalPort();
    }

    BackendClient client() {
        BackendClient client = new BackendClient("http://127.0.0.1:" + port(), CODE, true);
        client.supportsGemma = true;
        client.supportsOpenAI = false;
        return client;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new IOException("Closed");
            if (c != '\r') line.append((char) c);
        }
        return line.toString();
    }

    private void serve(Socket socket) throws IOException {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        OutputStream out = socket.getOutputStream();
        while (true) {
            String[] target = line(in).split(" ")[1].split("\\?", 2);
            int length = 0;
            boolean authorized = false;
            for (String header; !(header = line(in)).isEmpty(); ) {
                String lower = header.toLowerCase();
                if (lower.startsWith("content-length:")) length = Integer.parseInt(header.substring(15).trim());
                if (lower.startsWith("authorization:")) authorized = header.endsWith("Bearer " + CODE);
            }
            byte[] body = in.readNBytes(length);
            requests.incrementAndGet();
            String answer;
            try {
                Answer known = answers.get(target[0]);
                answer = !authorized ? "401" : known == null ? "404" : known.to(target.length > 1 ? target[1] : "", body);
            } catch (Exception e) {
                answer = "500";
            }
            int status = answer.matches("(?s)\\d{3}.*") ? Integer.parseInt(answer.substring(0, 3)) : 200;
            String text = status == 200 ? answer
                    : "{\"error\":\"" + (answer.length() > 3 ? answer.substring(4) : "Error " + status) + "\"}";
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.flush();
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            server.close();
            for (Socket socket : connections) socket.close();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
