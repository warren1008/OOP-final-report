package arena;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** Public HTTP room gateway. Deploy behind HTTPS; game servers bind only to loopback. */
public final class InternetRoomServer implements AutoCloseable {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final HttpServer http;
    private final ThreadPoolExecutor workers;
    private final ScheduledExecutorService janitor;
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final byte[] createKey;
    private final int maxRooms;
    private final LongSupplier nanoTime;
    private final long idleNanos;
    private volatile boolean closed;

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args.length > 0 ? args[0] : System.getenv().getOrDefault("PORT", "8080"));
        String bind = System.getenv().getOrDefault("ARENA_BIND", "0.0.0.0");
        int count = Integer.parseInt(System.getenv().getOrDefault("ARENA_MAX_ROOMS", "4"));
        var server = new InternetRoomServer(new InetSocketAddress(bind, port), System.getenv("ARENA_CREATE_KEY"), count);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "internet-room-shutdown"));
        System.out.println("房間服務已啟動，連線埠 " + server.port() + "。公開使用時請由 HTTPS 入口轉送；檢查路徑 /healthz。");
    }

    InternetRoomServer(InetSocketAddress bind, String key, int maxRooms) throws IOException {
        this(bind, key, maxRooms, System::nanoTime, TimeUnit.MILLISECONDS.toNanos(InternetWire.SESSION_MILLIS));
    }
    InternetRoomServer(InetSocketAddress bind, String key, int maxRooms, LongSupplier clock, long idleNanos) throws IOException {
        if (key == null || key.length() < 12 || key.length() > 128)
            throw new IOException("請先設定 ARENA_CREATE_KEY 開房密碼，長度 12 到 128 字；不要使用學校帳號密碼。");
        if (maxRooms < 1 || maxRooms > 8 || idleNanos <= 0) throw new IOException("房間服務設定不正確。");
        this.createKey = key.getBytes(StandardCharsets.UTF_8); this.maxRooms = maxRooms;
        this.nanoTime = Objects.requireNonNull(clock); this.idleNanos = idleNanos;
        // Bound incomplete HTTP requests as well as queued work. Set before the first HttpServer instance.
        defaultProperty("sun.net.httpserver.maxReqTime", "10");
        defaultProperty("sun.net.httpserver.maxRspTime", "10");
        workers = new ThreadPoolExecutor(Math.min(64, maxRooms * 10 + 4), 64, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(128),
                job -> ArenaWire.daemon("internet-http", job), new ThreadPoolExecutor.AbortPolicy());
        workers.allowCoreThreadTimeOut(true);
        janitor = Executors.newSingleThreadScheduledExecutor(job -> ArenaWire.daemon("internet-cleanup", job));
        HttpServer started = null;
        try {
            started = HttpServer.create(bind, 64);
            started.setExecutor(workers); started.createContext("/", this::handle); started.start();
            janitor.scheduleWithFixedDelay(this::expire, 1, 1, TimeUnit.SECONDS);
            http = started;
        } catch (IOException | RuntimeException ex) {
            if (started != null) started.stop(0);
            janitor.shutdownNow(); workers.shutdownNow(); throw ex;
        }
    }
    private static void defaultProperty(String name, String value) { if (System.getProperty(name) == null) System.setProperty(name, value); }
    public int port() { return http.getAddress().getPort(); }
    int roomCount() { return rooms.size(); }
    int sessionCount() { return sessions.size(); }

    private void handle(HttpExchange exchange) {
        try {
            String path = exchange.getRequestURI().getRawPath();
            if (path.equals("/healthz") && exchange.getRequestMethod().equals("GET")) {
                respond(exchange, 200, "text/plain; charset=utf-8", "Snake rooms ready; API 1; game V5\n".getBytes(StandardCharsets.UTF_8)); return;
            }
            if (!exchange.getRequestMethod().equals("POST")) throw new Failure(405, "這個位址不是遊戲入口。");
            if (exchange.getRequestURI().getRawQuery() != null) throw new Failure(400, "請使用正式遊戲連線。");
            if (!Set.of("create", "join", "frame", "input", "leave").stream().anyMatch(p -> path.equals(InternetWire.API + p)))
                throw new Failure(404, "找不到這個服務，請確認網址。");
            byte[] body = InternetWire.limited(exchange.getRequestBody(), InternetWire.MAX_REQUEST);
            try (var in = InternetWire.input(body)) {
                switch (path.substring(InternetWire.API.length())) {
                    case "create" -> {
                        InternetWire.header(in); String name = playerName(in.readUTF()), key = in.readUTF(); InternetWire.end(in);
                        if (!MessageDigest.isEqual(createKey, key.getBytes(StandardCharsets.UTF_8))) throw new Failure(403, "開房密碼不對，請向主機管理者確認。");
                        Session session = create(name);
                        try { binary(exchange, InternetWire.welcome(session.welcome())); }
                        catch (IOException ex) { remove(session); throw ex; }
                    }
                    case "join" -> {
                        InternetWire.header(in); String name = playerName(in.readUTF()), code = InternetWire.code(in.readUTF()); InternetWire.end(in);
                        Room room = rooms.get(code); if (room == null) throw new Failure(404, "找不到這個房間，請確認房號，或請房主重開。");
                        Session session = room.add(name, false);
                        try { binary(exchange, InternetWire.welcome(session.welcome())); }
                        catch (IOException ex) { remove(session); throw ex; }
                    }
                    case "frame" -> {
                        Session session = authenticated(exchange); long since = in.readLong(); InternetWire.end(in);
                        if (since < -1) throw new Failure(400, "更新資料不正確。");
                        if (!session.polling.compareAndSet(false, true)) throw new Failure(409, "請勿重複開啟相同連線。");
                        try {
                            long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(350);
                            FrameState frame;
                            do {
                                check(session); frame = session.client.frame();
                                if (frame != null && frame.tick() != since) break;
                                if (System.nanoTime() >= until) break;
                                Thread.sleep(8);
                            } while (true);
                            if (frame == null) throw new Failure(503, "房間正在準備，請稍後再試。");
                            binary(exchange, ArenaWire.encode(frame));
                        } finally { session.polling.set(false); }
                    }
                    case "input" -> {
                        Session session = authenticated(exchange); long sequence = in.readLong();
                        Double angle = in.readBoolean() ? in.readDouble() : null;
                        int count = in.readUnsignedByte();
                        if (sequence < 1 || count > 128 || (angle != null && !Double.isFinite(angle))) throw new Failure(400, "操作資料不正確。");
                        byte[] actions = new byte[count];
                        for (int i = 0; i < count; i++) {
                            actions[i] = in.readByte();
                            if (Byte.toUnsignedInt(actions[i]) > ArenaWire.FIRST_SKILL + FrameState.SKILL_SLOTS - 1)
                                throw new Failure(400, "操作資料不正確。");
                        }
                        InternetWire.end(in);
                        synchronized (session) {
                            check(session);
                            if (sequence > session.sequence) { session.client.relayInput(angle, actions); session.sequence = sequence; }
                        }
                        binary(exchange, new byte[0]);
                    }
                    case "leave" -> { Session session = authenticated(exchange); InternetWire.end(in); remove(session); binary(exchange, new byte[0]); }
                    default -> throw new Failure(404, "找不到這個服務。");
                }
            }
        } catch (Failure ex) { error(exchange, ex.status, ex.getMessage()); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); error(exchange, 503, "房間服務正在結束。"); }
        catch (IOException | IllegalArgumentException ex) { error(exchange, 400, "資料不完整或連線已結束，請回大廳再試。"); }
        catch (RuntimeException ex) { error(exchange, 500, "房間服務暫時無法使用，請稍後再試。"); }
        finally { exchange.close(); }
    }
    private Session authenticated(HttpExchange exchange) throws Failure {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : "";
        Session session = token.matches("[A-Za-z0-9_-]{43}") ? sessions.get(token) : null;
        if (session == null) throw new Failure(410, "房間已關閉或連線已逾時，請回大廳重新加入。");
        check(session); session.seen = nanoTime.getAsLong(); return session;
    }
    private void check(Session session) throws Failure {
        if (closed || session.room.closed || session.closed || nanoTime.getAsLong() - session.seen >= idleNanos
                || session.client.error() != null) {
            remove(session); throw new Failure(410, "房間已關閉或連線已中斷，請回大廳重新加入。");
        }
    }
    private static String playerName(String value) throws Failure {
        String name = value.strip(); if (!ArenaWire.validName(name)) throw new Failure(400, ArenaWire.NAME_HINT); return name;
    }
    private synchronized Session create(String name) throws IOException {
        if (closed) throw new Failure(503, "房間服務正在結束。");
        if (rooms.size() >= maxRooms) throw new Failure(503, "目前房間已滿，請稍後再開房。");
        String code;
        do { StringBuilder b = new StringBuilder(); for (int i = 0; i < 10; i++) b.append(ALPHABET.charAt(random.nextInt(ALPHABET.length()))); code = b.toString(); } while (rooms.containsKey(code));
        Room room = new Room(code); rooms.put(code, room);
        try { return room.add(name, true); }
        catch (IOException ex) { room.close(); throw ex; }
    }
    void expire() {
        for (Session session : sessions.values()) {
            if (nanoTime.getAsLong() - session.seen >= idleNanos || session.client.error() != null) remove(session);
        }
    }
    private void remove(Session session) {
        if (session.owner) { session.room.close(); return; }
        synchronized (session.room) { session.closed = true; sessions.remove(session.token, session); session.room.members.remove(session.token); session.client.close(); }
    }
    private final class Room implements AutoCloseable {
        final String code; final ArenaServer server;
        final Map<String, Session> members = new HashMap<>();
        volatile boolean closed;
        Room(String code) throws IOException { this.code = code; server = new ArenaServer(InetAddress.getLoopbackAddress(), 0); }
        synchronized Session add(String name, boolean owner) throws IOException {
            if (closed) throw new Failure(404, "房間已關閉，請向朋友確認新房號。");
            if (members.size() >= FrameState.MAX_PLAYERS) throw new Failure(409, "房間已經有 5 人囉，等有人離開再試。");
            ArenaClient client = new ArenaClient(InetAddress.getLoopbackAddress().getHostAddress(), server.port(), name);
            byte[] secret = new byte[32]; String token;
            do { random.nextBytes(secret); token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret); } while (sessions.containsKey(token));
            Session session = new Session(this, token, owner, client);
            members.put(token, session); sessions.put(token, session); return session;
        }
        @Override public synchronized void close() {
            if (closed) return; closed = true; rooms.remove(code, this);
            for (Session member : members.values()) { member.closed = true; sessions.remove(member.token, member); member.client.close(); }
            members.clear(); server.close();
        }
    }
    private final class Session {
        final Room room; final String token; final boolean owner; final ArenaClient client;
        final AtomicBoolean polling = new AtomicBoolean();
        volatile long seen; volatile boolean closed; long sequence;
        Session(Room room, String token, boolean owner, ArenaClient client) { this.room = room; this.token = token; this.owner = owner; this.client = client; seen = nanoTime.getAsLong(); }
        InternetWire.Welcome welcome() { return new InternetWire.Welcome(token, room.code, owner, client.id()); }
    }
    private static void binary(HttpExchange exchange, byte[] bytes) throws IOException { respond(exchange, 200, "application/octet-stream", bytes); }
    private static void error(HttpExchange exchange, int code, String text) { try { respond(exchange, code, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) {} }
    private static void respond(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type); exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) exchange.getResponseBody().write(bytes);
    }
    private static final class Failure extends IOException {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }
    @Override public synchronized void close() {
        if (closed) return; closed = true; janitor.shutdownNow(); http.stop(0);
        for (Room room : rooms.values()) room.close(); workers.shutdownNow();
    }
}
