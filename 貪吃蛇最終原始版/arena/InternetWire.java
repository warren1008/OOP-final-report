package arena;

import java.io.*;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;

/** Small HTTP envelope; the enclosed game frame remains ArenaWire VERSION 5. */
final class InternetWire {
    static final String API = "/api/v1/";
    static final int MAGIC = 0x534E4931, VERSION = 1, MAX_REQUEST = 4096, MAX_RESPONSE = 16_000_000;
    static final long SESSION_MILLIS = 30_000;
    interface Write { void write(DataOutputStream out) throws IOException; }
    record Welcome(String token, String code, boolean owner, int id) {}
    private InternetWire() {}

    static URI endpoint(String text) throws IOException {
        try {
            URI uri = new URI(text == null ? "" : text.strip());
            String host = uri.getHost();
            boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
                    || "[::1]".equals(host) || "::1".equals(host);
            if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                    || !("https".equalsIgnoreCase(uri.getScheme()) || (loopback && "http".equalsIgnoreCase(uri.getScheme())))) {
                throw new IOException("請填完整的 https:// 房間服務網址。本機測試才可使用 http://127.0.0.1。");
            }
            String path = uri.getPath();
            if (path != null && !path.isEmpty() && !path.equals("/")) {
                throw new IOException("請填服務首頁網址，不要加上 /api 路徑。");
            }
            return new URI(uri.getScheme(), null, host, uri.getPort(), "/", null, null);
        } catch (URISyntaxException | IllegalArgumentException ex) {
            throw new IOException("網址格式不對，請貼上主機管理者提供的完整網址。", ex);
        }
    }

    static byte[] bytes(Write writer) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) { writer.write(out); }
        return buffer.toByteArray();
    }
    static void header(DataOutputStream out) throws IOException {
        out.writeInt(MAGIC); out.writeShort(VERSION); out.writeShort(ArenaWire.VERSION);
    }
    static void header(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC || in.readUnsignedShort() != VERSION || in.readUnsignedShort() != ArenaWire.VERSION)
            throw new IOException("版本不一樣，請和組員下載同一份跨網路版本。");
    }
    static DataInputStream input(byte[] data) { return new DataInputStream(new ByteArrayInputStream(data)); }
    static void end(DataInputStream in) throws IOException {
        if (in.read() != -1) throw new IOException("資料格式不正確。");
    }
    static String code(String value) throws IOException {
        String code = value == null ? "" : value.strip().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-HJ-NP-Z2-9]{10}")) throw new IOException("房號是 10 碼，請直接貼上朋友給的房號。");
        return code;
    }
    static byte[] welcome(Welcome value) throws IOException {
        return bytes(out -> { header(out); out.writeUTF(value.token()); out.writeUTF(value.code());
            out.writeBoolean(value.owner()); out.writeInt(value.id()); });
    }
    static Welcome welcome(byte[] data) throws IOException {
        try (var in = input(data)) {
            header(in); String token = in.readUTF(), code = code(in.readUTF());
            boolean owner = in.readBoolean(); int id = in.readInt(); end(in);
            if (!token.matches("[A-Za-z0-9_-]{43}") || id < 1) throw new IOException("房間回應格式不正確。");
            return new Welcome(token, code, owner, id);
        }
    }
    static byte[] limited(InputStream stream, int max) throws IOException {
        byte[] data = stream.readNBytes(max + 1);
        if (data.length > max) throw new IOException("回應太大，已停止這次連線。");
        return data;
    }
    static String error(byte[] data) {
        String text = new String(data, StandardCharsets.UTF_8).strip();
        return text.isEmpty() || text.length() > 240 || text.chars().anyMatch(c -> c < 32 && c != 10)
                || text.startsWith("<") ? "房間服務暫時沒有回應，請稍後再試。" : text;
    }
}
