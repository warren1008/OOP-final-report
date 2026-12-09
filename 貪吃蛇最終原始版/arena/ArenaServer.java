package arena;

import static arena.FrameState.MAX_PLAYERS;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class ArenaServer implements AutoCloseable {
    public static void main(String[] args) throws IOException {
        int port = args.length == 0 ? 5277 : Integer.parseInt(args[0]);
        ArenaServer server = new ArenaServer(port);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "arena-shutdown"));
        System.out.println("伺服器已啟動，玩家可使用 TCP 連線埠 " + server.port() + " 加入房間。");
    }

    private final ArenaWorld world = new ArenaWorld();
    private final ServerSocket listener;
    private final Set<Peer> peers = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(
            job -> ArenaWire.daemon("arena-simulation", job));
    private volatile boolean closed;

    public ArenaServer(int port) throws IOException {
        this(null, port);
    }

    ArenaServer(InetAddress address, int port) throws IOException {
        if (port < 0 || port > 65535) throw new IOException("連接埠必須介於 0 到 65535。");
        listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress(address, port));
        } catch (IOException ex) {
            listener.close();
            throw new IOException("房間沒開成，這個連線埠可能正在使用。試試換一個號碼。", ex);
        }
        clock.scheduleAtFixedRate(this::tick, 0, 1000 / FrameState.TICKS_PER_SECOND, TimeUnit.MILLISECONDS);
        Thread acceptThread = new Thread(this::acceptLoop, "arena-listener");
        acceptThread.setDaemon(false);
        acceptThread.start();
    }

    public int port() {
        return listener.getLocalPort();
    }

    private void acceptLoop() {
        try {
            while (!closed) {
                Socket socket = listener.accept();
                // Bound the number of incomplete handshakes as well as active players.
                if (peers.size() >= MAX_PLAYERS + 12) {
                    socket.close();
                    continue;
                }
                Peer peer = new Peer(socket);
                peers.add(peer);
                if (closed) {
                    peer.closeSocket();
                    peers.remove(peer);
                } else {
                    ArenaWire.daemon("arena-player-reader", peer::read).start();
                }
            }
        } catch (IOException ex) {
            if (!closed) close();
        }
    }

    private void tick() {
        FrameState frame;
        List<Peer> players;
        synchronized (world) {
            players = peers.stream().filter(peer -> peer.joined).toList();
            if (players.isEmpty()) return;
            for (Peer peer : players) {
                for (byte action : peer.actions.take()) {
                    switch (action) {
                        case ArenaWire.RESPAWN -> world.respawn(peer.id);
                        case ArenaWire.BOOST_ON -> world.setBoost(peer.id,true);
                        case ArenaWire.BOOST_OFF -> world.setBoost(peer.id,false);
                        default -> world.useSkill(peer.id, action - ArenaWire.FIRST_SKILL);
                    }
                }
                Double angle = peer.angle.getAndSet(null);
                if (angle != null) world.steer(peer.id, angle);
            }
            world.step();
            frame = world.snapshot();
        }
        byte[] packet = ArenaWire.encode(frame);
        for (Peer peer : players) peer.offer(packet);
    }

    @Override
    public void close() {
        closed = true;
        clock.shutdownNow();
        try {
            listener.close();
        } catch (IOException ignored) {}
        for (Peer peer : peers) peer.closeSocket();
    }

    private final class Peer {
        private final Socket socket;
        private final AtomicReference<Double> angle = new AtomicReference<>();
        private final ArenaWire.Actions actions = new ArenaWire.Actions();
        private volatile boolean joined;
        private int id = -1;
        private boolean stopped;
        private byte[] latest;

        Peer(Socket socket) {
            this.socket = socket;
        }

        void read() {
            try {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(5000);
                var deadline = new SocketReadDeadline(socket);
                var in = new DataInputStream(new BufferedInputStream(deadline));
                var out = new DataOutputStream(socket.getOutputStream());
                deadline.begin(5000);
                if (in.readInt() != ArenaWire.MAGIC || in.readUnsignedShort() != ArenaWire.VERSION) {
                    out.writeByte(ArenaWire.INCOMPATIBLE);
                    return;
                }
                String name = in.readUTF().strip();
                if (!ArenaWire.validName(name)) {
                    out.writeByte(ArenaWire.BAD_NAME);
                    return;
                }
                try {
                    synchronized (world) {
                        id = world.add(name);
                    }
                } catch (IllegalStateException full) {
                    out.writeByte(ArenaWire.ROOM_FULL);
                    return;
                }
                out.writeByte(ArenaWire.JOINED);
                out.writeInt(id);
                out.flush();
                socket.setSoTimeout(12_000);
                joined = true;
                ArenaWire.daemon("arena-player-writer", () -> write(out)).start();
                while (!closed) {
                    deadline.begin(12_000);
                    switch (in.readUnsignedByte()) {
                        case ArenaWire.STEER -> {
                            double requested = in.readDouble();
                            if (!Double.isFinite(requested)) return;
                            angle.set(requested);
                        }
                        case ArenaWire.ACTION_BATCH -> {
                            if (!actions.addBatch(ArenaWire.readActions(in))) return;
                        }
                        case ArenaWire.HEARTBEAT -> { }
                        default -> { return; }
                    }
                }
            } catch (IOException ignored) {
                // EOF, heartbeat expiry and explicit close all release the same room slot.
            } finally {
                closeSocket();
                synchronized (world) {
                    joined = false;
                    if (id != -1) world.remove(id);
                }
                peers.remove(this);
            }
        }

        synchronized void offer(byte[] packet) {
            latest = packet;
            notifyAll();
        }

        void write(DataOutputStream out) {
            try {
                while (true) {
                    byte[] packet;
                    synchronized (this) {
                        while (!stopped && latest == null) wait();
                        if (stopped) return;
                        packet = latest;
                        latest = null;
                    }
                    // A slow player can hold up only this writer. Pending snapshots coalesce.
                    out.write(packet);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // Closing the socket also wakes the reader, which removes the player.
            } finally {
                closeSocket();
            }
        }

        void closeSocket() {
            synchronized (this) {
                stopped = true;
                notifyAll();
            }
            try {
                socket.close();
            } catch (IOException ignored) {}
        }
    }
}
