package app.liveinterpreter;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** A Worker on this computer. Answers can be replaced per path. */
final class FakeWorker implements AutoCloseable {
    interface Answer {
        /** Returns JSON, or a number for an error status. */
        String to(String query, byte[] body) throws Exception;
    }

    static final String CODE = "test-code-test-code-test-code";
    private final HttpServer server;
    /** Client ports, one per TCP connection. */
    final Set<Integer> connections = ConcurrentHashMap.newKeySet();
    final AtomicInteger requests = new AtomicInteger();
    final ConcurrentHashMap<String, Answer> answers = new ConcurrentHashMap<>();

    FakeWorker() throws IOException {
        this(0);
    }

    FakeWorker(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 50);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        answers.put("/health", (query, body) -> "{\"version\":1,\"openai\":false,\"cloudflareWhisper\":true,\"gemma\":true}");
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    BackendClient client() {
        BackendClient client = new BackendClient("http://127.0.0.1:" + port(), CODE, true);
        client.supportsGemma = true;
        client.supportsOpenAI = false;
        return client;
    }

    private void handle(HttpExchange exchange) throws IOException {
        connections.add(exchange.getRemoteAddress().getPort());
        requests.incrementAndGet();
        byte[] body = exchange.getRequestBody().readAllBytes();
        String answer;
        try {
            Answer known = answers.get(exchange.getRequestURI().getPath());
            answer = !("Bearer " + CODE).equals(exchange.getRequestHeaders().getFirst("Authorization")) ? "401"
                    : known == null ? "404" : known.to(String.valueOf(exchange.getRequestURI().getQuery()), body);
        } catch (Exception e) {
            answer = "500";
        }
        int status = answer.matches("\\d{3}.*") ? Integer.parseInt(answer.substring(0, 3)) : 200;
        String text = status == 200 ? answer : "{\"error\":\"" + (answer.length() > 3 ? answer.substring(4) : "Error " + status) + "\"}";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
