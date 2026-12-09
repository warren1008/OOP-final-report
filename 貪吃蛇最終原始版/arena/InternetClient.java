package arena;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Outbound HTTPS only. No inbound port or VPN is required on a player's computer. */
final class InternetClient implements ArenaConnection {
    private final URI endpoint;
    private final HttpClient http;
    private final InternetWire.Welcome welcome;
    private final AtomicReference<Double> angle = new AtomicReference<>();
    private final ArenaWire.Actions actions = new ArenaWire.Actions();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(job -> ArenaWire.daemon("internet-input", job));
    private final ExecutorService receiver = Executors.newSingleThreadExecutor(job -> ArenaWire.daemon("internet-frames", job));
    private volatile FrameState latest;
    private volatile String error;
    private volatile boolean closed;
    private long sequence, lastSend;

    static InternetClient connect(String address, String name, boolean create, String roomCode, char[] key) throws IOException {
        URI endpoint = InternetWire.endpoint(address);
        String nickname = name == null ? "" : name.strip();
        if (!ArenaWire.validName(nickname)) throw new IOException(ArenaWire.NAME_HINT);
        String code = create ? "" : InternetWire.code(roomCode);
        char[] password = key == null ? new char[0] : key;
        try {
            if (create && (password.length < 12 || password.length > 128)) throw new IOException("開房密碼需 12 到 128 字，請向主機管理者取得。");
            byte[] data = InternetWire.bytes(out -> { InternetWire.header(out); out.writeUTF(nickname); out.writeUTF(create ? new String(password) : code); });
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
            byte[] reply = request(http, endpoint, create ? "create" : "join", null, data, InternetWire.MAX_REQUEST);
            return new InternetClient(endpoint, http, InternetWire.welcome(reply));
        } finally { java.util.Arrays.fill(password, '\0'); }
    }
    private InternetClient(URI endpoint, HttpClient http, InternetWire.Welcome welcome) {
        this.endpoint = endpoint; this.http = http; this.welcome = welcome; lastSend = System.nanoTime();
        receiver.execute(this::receive); sender.scheduleWithFixedDelay(this::send, 0, 40, TimeUnit.MILLISECONDS);
    }
    URI endpoint() { return endpoint; }
    String roomCode() { return welcome.code(); }
    boolean owner() { return welcome.owner(); }
    @Override public int id() { return welcome.id(); }
    @Override public FrameState frame() { return latest; }
    @Override public String error() { return error; }
    @Override public void steer(double requested) { if (Double.isFinite(requested)) angle.set(requested); }
    @Override public void setBoost(boolean held) { enqueue(held ? ArenaWire.BOOST_ON : ArenaWire.BOOST_OFF); }
    @Override public void useSkill(int slot) { if (slot >= 0 && slot < FrameState.SKILL_SLOTS) enqueue(ArenaWire.FIRST_SKILL + slot); }
    @Override public void respawn() { enqueue(ArenaWire.RESPAWN); }
    private void enqueue(int action) {
        if (!closed && !actions.add(action)) terminate("操作來不及送出，請回大廳重新加入。");
    }
    private void send() {
        if (closed) return;
        try {
            Double heading = angle.getAndSet(null); byte[] pending = actions.take(); long now = System.nanoTime();
            if (heading == null && pending.length == 0 && now - lastSend < TimeUnit.SECONDS.toNanos(3)) return;
            long next = ++sequence;
            byte[] body = InternetWire.bytes(out -> { out.writeLong(next); out.writeBoolean(heading != null);
                if (heading != null) out.writeDouble(heading); out.writeByte(pending.length); out.write(pending); });
            request(http, endpoint, "input", welcome.token(), body, InternetWire.MAX_REQUEST); lastSend = now;
        } catch (IOException ex) { terminate(ex.getMessage()); }
        catch (RuntimeException ex) { terminate("操作未能送出，請回大廳重新加入。"); }
    }
    private void receive() {
        try {
            while (!closed) {
                long since = latest == null ? -1 : latest.tick();
                byte[] body = InternetWire.bytes(out -> out.writeLong(since));
                byte[] data = request(http, endpoint, "frame", welcome.token(), body, InternetWire.MAX_RESPONSE);
                try (var in = InternetWire.input(data)) {
                    FrameState frame = ArenaWire.readFrame(in); InternetWire.end(in);
                    if (latest != null && frame.tick() < latest.tick()) throw new IOException("房間更新順序不對，請重新加入。");
                    if (frame.snakes().stream().noneMatch(s -> s.id() == id())) throw new IOException("房間已沒有你的連線，請重新加入。");
                    latest = frame;
                }
            }
        } catch (IOException ex) { terminate(ex.getMessage()); }
        catch (RuntimeException ex) { terminate("房間更新中斷，請回大廳重新加入。"); }
    }
    static byte[] request(HttpClient http, URI endpoint, String action, String token, byte[] body, int limit) throws IOException {
        var builder = HttpRequest.newBuilder(endpoint.resolve(InternetWire.API + action)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/octet-stream").header("Accept", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        CompletableFuture<HttpResponse<byte[]>> pending = http.sendAsync(builder.build(), info ->
                new LimitedBody(info.statusCode() == 200 ? limit : InternetWire.MAX_REQUEST));
        try {
            HttpResponse<byte[]> response = pending.get(5, TimeUnit.SECONDS);
                byte[] data = response.body();
                if (response.statusCode() != 200) throw new IOException(InternetWire.error(data));
                String type = response.headers().firstValue("Content-Type").orElse("");
                if (!type.startsWith("application/octet-stream")) throw new IOException("這個網址不是遊戲房間服務，請向主機管理者確認。");
                return data;
        } catch (InterruptedException ex) { pending.cancel(true); Thread.currentThread().interrupt(); throw new IOException("這次連線已取消。", ex); }
        catch (TimeoutException ex) { pending.cancel(true); throw new IOException("房間服務回應逾時，請確認主機是否正常。", ex); }
        catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof javax.net.ssl.SSLException) throw new IOException("網址的 HTTPS 憑證無法確認，請聯絡主機管理者。", cause);
            if (cause instanceof HttpTimeoutException || cause instanceof ConnectException) throw new IOException("房間服務沒有回應，請確認網址與主機是否已啟動。", cause);
            if (cause instanceof FriendlyFailure io) throw io;
            throw new IOException("房間服務連線中斷，請回大廳重新加入。", cause);
        }
    }
    /** Enforces both an allocation bound and a whole-response deadline, including chunked bodies. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int max;
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;
        LimitedBody(int max) { this.max = max; }
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                int count = chunk.remaining();
                if (count > max - data.size()) { subscription.cancel(); result.completeExceptionally(new FriendlyFailure("回應太大，已停止這次連線。")); return; }
                byte[] bytes = new byte[count]; chunk.get(bytes); data.writeBytes(bytes);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable cause) { result.completeExceptionally(cause); }
        @Override public void onComplete() { result.complete(data.toByteArray()); }
    }
    private static final class FriendlyFailure extends IOException {
        FriendlyFailure(String message) { super(message); }
    }
    private synchronized void terminate(String message) {
        if (closed) return; closed = true; error = message; sender.shutdownNow(); receiver.shutdownNow();
        // A short non-daemon leave task lets a normal window close release the room before JVM exit.
        Thread leave = new Thread(() -> { try { request(http, endpoint, "leave", welcome.token(), new byte[0], InternetWire.MAX_REQUEST); } catch (IOException ignored) {} }, "internet-leave");
        leave.start();
    }
    @Override public void close() { terminate(null); }
}
