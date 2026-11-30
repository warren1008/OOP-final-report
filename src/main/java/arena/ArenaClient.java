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
    private volatile FrameState latest;
    private volatile String error;
    private volatile boolean closed;
    private long lastSend;

    public ArenaClient(String host, int port, String name) throws IOException {
        String playerName = name == null ? "" : name.strip();
        if (!ArenaWire.validName(playerName)) throw new IOException(ArenaWire.NAME_HINT);
        if (host == null || host.isBlank()) throw new IOException("請輸入房主的 IP 位址或主機名稱。");
        if (port < 1 || port > 65535) throw new IOException("連接埠必須介於 1 到 65535。");

        try {
            try {
                socket.connect(new InetSocketAddress(host.strip(), port), 5000);
            } catch (UnknownHostException ex) {
                throw new IOException("找不到這個主機，請確認房主位址。", ex);
            } catch (IOException ex) {
                throw new IOException("無法連上房間，請確認房間位址與連接埠。", ex);
            }
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            var deadline = new SocketReadDeadline(socket);
            var in = new DataInputStream(new BufferedInputStream(deadline));
            out.writeInt(ArenaWire.MAGIC);
            out.writeShort(ArenaWire.VERSION);
            out.writeUTF(playerName);
            out.flush();
            deadline.begin(5000);
            int status = in.readUnsignedByte();
            switch (status) {
                case ArenaWire.JOINED -> id = in.readInt();
                case ArenaWire.ROOM_FULL -> throw new IOException("房間已滿，最多容納 5 位玩家。");
                case ArenaWire.BAD_NAME -> throw new IOException(ArenaWire.NAME_HINT);
                default -> throw new IOException("遊戲版本不相容，請和房主使用同一版遊戲。");
            }
            socket.setSoTimeout(8000);
            lastSend = System.nanoTime();
            sender.scheduleWithFixedDelay(() -> send(out), 0, 40, TimeUnit.MILLISECONDS);
            ArenaWire.daemon("arena-snapshots", () -> receive(in, deadline)).start();
        } catch (SocketTimeoutException | EOFException ex) {
            close();
            throw new IOException("房間沒有回應，請確認房主已開始遊戲。", ex);
        } catch (IOException ex) {
            close();
            throw ex;
        }
    }

    public int id() {
        return id;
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

    public void setBoost(boolean active) {
        enqueue(active ? ArenaWire.BOOST_ON : ArenaWire.BOOST_OFF);
    }

    public void useSkill(int slot) {
        if (slot >= 0 && slot < FrameState.SKILL_SLOTS) enqueue(ArenaWire.FIRST_SKILL + slot);
    }

    private void enqueue(int action) {
        if (!closed && !actions.add(action)) terminate("操作佇列已滿，請重新加入房間。");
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
            terminate("與房主的連線已中斷。");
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
            terminate("房主連線逾時，請重新加入房間。");
        } catch (IOException ex) {
            terminate("與房主的連線已中斷。");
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
