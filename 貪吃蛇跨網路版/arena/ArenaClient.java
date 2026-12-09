package arena;

import java.awt.*;
import java.awt.geom.*;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;

public final class ArenaClient implements AutoCloseable {
    public static void main(String[] args) {
        openLobby();
    }

    /** 啟動玩家大廳，可選擇加入房間或在本機開房。 */
    public static void openLobby() {
        SwingUtilities.invokeLater(SnakeArena::new);
    }

    private final Socket socket = new Socket();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(
            job -> ArenaWire.daemon("arena-input", job));
    private final AtomicReference<Double> angle = new AtomicReference<>();
    private final ArenaWire.Actions actions = new ArenaWire.Actions();
    private final int id;
    private final String roomCode;
    private volatile FrameState latest;
    private volatile String error;
    private volatile boolean closed;
    private long lastSend;

    public ArenaClient(String host, int port, String name) throws IOException {
        this(host, port, name, false, false, "");
    }

    static ArenaClient online(String host, int port, String name, boolean create, String code) throws IOException {
        return new ArenaClient(host, port, name, true, create, ArenaWire.normalizeRoomCode(code));
    }

    private ArenaClient(String host, int port, String name, boolean online, boolean create, String code) throws IOException {
        String playerName = name == null ? "" : name.strip();
        try {
            if (!ArenaWire.validName(playerName)) throw new IOException(ArenaWire.NAME_HINT);
            if (host == null || host.isBlank()) {
                throw new IOException(online ? "請填線上伺服器的 IP 或網域。" : "請填朋友給你的 IP。");
            }
            if (port < 1 || port > 65535) throw new IOException("連線埠請填 1 到 65535，不確定就用 5277。");
            if (online && !create && !ArenaWire.validRoomCode(code)) throw new IOException(ArenaWire.ROOM_CODE_HINT);
            try {
                socket.connect(new InetSocketAddress(host.strip(), port), 5000);
            } catch (UnknownHostException ex) {
                throw new IOException(online ? "找不到線上伺服器，請確認 IP 或網域。"
                        : "找不到這個房主，請看看 IP 有沒有打錯。", ex);
            } catch (IOException ex) {
                throw new IOException(online ? "連不上線上伺服器，請確認伺服器已啟動、位址和連線埠正確。"
                        : "連不上房間，請確認房主已開房、IP 和連線埠都填對了。", ex);
            }
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            var deadline = new SocketReadDeadline(socket);
            var in = new DataInputStream(new BufferedInputStream(deadline));
            out.writeInt(online ? ArenaWire.ONLINE_MAGIC : ArenaWire.MAGIC);
            out.writeShort(ArenaWire.VERSION);
            out.writeUTF(playerName);
            if (online) {
                out.writeBoolean(create);
                if (!create) out.writeUTF(code);
            }
            out.flush();
            deadline.begin(5000);
            int status = in.readUnsignedByte();
            switch (status) {
                case ArenaWire.JOINED -> id = in.readInt();
                case ArenaWire.ROOM_FULL -> throw new IOException("房間已經有 5 人囉，等有人離開再試。");
                case ArenaWire.BAD_NAME -> throw new IOException(ArenaWire.NAME_HINT);
                case ArenaWire.ROOM_NOT_FOUND -> throw new IOException("找不到這個房間，請確認伺服器和房間代碼。");
                case ArenaWire.SERVER_BUSY -> throw new IOException("線上伺服器的房間已滿，請稍後再試。");
                default -> throw new IOException(online ? "伺服器的版本或模式不相容，請確認它已啟用跨網路模式。"
                        : "你和房主的版本不一樣，請下載同一份遊戲再加入。");
            }
            roomCode = online ? in.readUTF() : null;
            if (online && !ArenaWire.validRoomCode(roomCode)) throw new IOException("收到無效的房間代碼。");
            socket.setSoTimeout(8000);
            lastSend = System.nanoTime();
            sender.scheduleWithFixedDelay(() -> send(out), 0, 40, TimeUnit.MILLISECONDS);
            ArenaWire.daemon("arena-snapshots", () -> receive(in, deadline)).start();
        } catch (SocketTimeoutException | EOFException ex) {
            close();
            throw new IOException(online ? "線上伺服器一直沒有回應，請確認伺服器狀態。"
                    : "房間一直沒有回應，請問問房主是不是已經開房。", ex);
        } catch (IOException ex) {
            close();
            throw ex;
        }
    }

    public int id() {
        return id;
    }

    String roomCode() {
        return roomCode;
    }

    public FrameState frame() {
        return latest;
    }

    public String error() {
        return error;
    }

    public void steer(double heading) {
        if (Double.isFinite(heading)) angle.set(heading);
    }

    public void respawn() {
        enqueue(ArenaWire.RESPAWN);
    }

    public void setBoost(boolean held) { enqueue(held ? ArenaWire.BOOST_ON : ArenaWire.BOOST_OFF); }

    public void useSkill(int slot) {
        if (slot >= 0 && slot < FrameState.SKILL_SLOTS) enqueue(ArenaWire.FIRST_SKILL + slot);
    }

    private void enqueue(int action) {
        if (!closed && !actions.add(action)) terminate("剛剛的操作來不及送出，請回大廳重新加入。");
    }

    private void send(DataOutputStream out) {
        try {
            Double heading = angle.getAndSet(null);
            byte[] pending = actions.take();
            long now = System.nanoTime();
            if (pending.length > 0) ArenaWire.writeActions(out, pending);
            if (heading != null) {
                out.writeByte(ArenaWire.STEER);
                out.writeDouble(heading);
            }
            if (pending.length == 0 && heading == null) {
                if (now - lastSend < TimeUnit.SECONDS.toNanos(3)) return;
                out.writeByte(ArenaWire.HEARTBEAT);
            }
            out.flush();
            lastSend = now;
        } catch (IOException ex) {
            terminate("和房主斷線了，請回大廳重新加入。");
        }
    }

    private void receive(DataInputStream in, SocketReadDeadline deadline) {
        try {
            while (!closed) {
                deadline.begin(8000);
                FrameState next = ArenaWire.readFrame(in);
                if (latest != null && next.tick() < latest.tick()) throw new IOException("過期的房間狀態。");
                latest = next;
            }
        } catch (SocketTimeoutException ex) {
            terminate("等太久沒收到房間回應，請回大廳重新加入。");
        } catch (IOException ex) {
            terminate("和房主斷線了，請回大廳重新加入。");
        }
    }

    private synchronized void terminate(String message) {
        if (closed) return;
        closed = true;
        error = message;
        sender.shutdownNow();
        try {
            socket.close();
        } catch (IOException ignored) {}
    }

    @Override
    public void close() {
        terminate(null);
    }
}
