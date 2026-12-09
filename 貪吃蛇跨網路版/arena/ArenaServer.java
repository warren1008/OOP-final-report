package arena;

import static arena.FrameState.MAX_PLAYERS;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class ArenaServer implements AutoCloseable {
    private static final int MAX_ONLINE_ROOMS = 16;
    private static final int PENDING_HANDSHAKES = 12;
    private static final SecureRandom ROOM_RANDOM = new SecureRandom();

    public static void main(String[] args) throws IOException {
        boolean online = args.length > 0 && args[0].equals("--online");
        int portIndex = online ? 1 : 0;
        int port = args.length <= portIndex ? 5277 : Integer.parseInt(args[portIndex]);
        ArenaServer server = new ArenaServer(port, online);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "arena-shutdown"));
        String mode = online ? "跨網路伺服器" : "伺服器";
        System.out.println(mode + "已啟動，玩家可使用 TCP 連線埠 " + server.port() + " 加入房間。");
    }

    private final boolean online;
    private final ArenaWorld world;
    private final Map<String, ArenaWorld> onlineRooms = new ConcurrentHashMap<>();
    private final int peerLimit;
    private final ServerSocket listener;
    private final Set<Peer> peers = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(
            job -> ArenaWire.daemon("arena-simulation", job));
    private volatile boolean closed;

    public ArenaServer(int port) throws IOException {
        this(port, false);
    }

    ArenaServer(int port, boolean online) throws IOException {
        if (port < 0 || port > 65535) throw new IOException("連接埠必須介於 0 到 65535。");
        this.online = online;
        world = online ? null : new ArenaWorld();
        peerLimit = (online ? MAX_ONLINE_ROOMS : 1) * MAX_PLAYERS + PENDING_HANDSHAKES;
        listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress(port));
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
                if (peers.size() >= peerLimit) {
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
        if (online) {
            for (ArenaWorld stage : onlineRooms.values()) tick(stage);
        } else {
            tick(world);
        }
    }

    private void tick(ArenaWorld stage) {
        FrameState frame;
        List<Peer> players;
        synchronized (stage) {
            players = peers.stream().filter(peer -> peer.joined && peer.stage == stage).toList();
            if (players.isEmpty()) return;
            for (Peer peer : players) {
                for (byte action : peer.actions.take()) {
                    switch (action) {
                        case ArenaWire.RESPAWN -> stage.respawn(peer.id);
                        case ArenaWire.BOOST_ON -> stage.setBoost(peer.id,true);
                        case ArenaWire.BOOST_OFF -> stage.setBoost(peer.id,false);
                        default -> stage.useSkill(peer.id, action - ArenaWire.FIRST_SKILL);
                    }
                }
                Double angle = peer.angle.getAndSet(null);
                if (angle != null) stage.steer(peer.id, angle);
            }
            stage.step();
            frame = stage.snapshot();
        }
        byte[] packet = ArenaWire.encode(frame);
        for (Peer peer : players) peer.offer(packet);
    }

    private static String newRoomCode() {
        String alphabet = ArenaWire.ROOM_CODE_ALPHABET;
        StringBuilder code = new StringBuilder(ArenaWire.ROOM_CODE_LENGTH);
        for (int i = 0; i < ArenaWire.ROOM_CODE_LENGTH; i++) {
            code.append(alphabet.charAt(ROOM_RANDOM.nextInt(alphabet.length())));
        }
        return code.toString();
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
        private ArenaWorld stage;
        private String roomCode;
        private boolean roomOwner;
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
                int expectedMagic = online ? ArenaWire.ONLINE_MAGIC : ArenaWire.MAGIC;
                if (in.readInt() != expectedMagic || in.readUnsignedShort() != ArenaWire.VERSION) {
                    out.writeByte(ArenaWire.INCOMPATIBLE);
                    return;
                }
                String name = in.readUTF().strip();
                if (!ArenaWire.validName(name)) {
                    out.writeByte(ArenaWire.BAD_NAME);
                    return;
                }
                int result = online ? enterOnline(name, in) : enter(world, name);
                out.writeByte(result);
                if (result != ArenaWire.JOINED) return;
                out.writeInt(id);
                if (online) out.writeUTF(roomCode);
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
                leaveRoom();
                peers.remove(this);
            }
        }

        private int enter(ArenaWorld destination, String name) {
            try {
                id = destination.add(name);
                stage = destination;
                return ArenaWire.JOINED;
            } catch (IllegalStateException full) {
                return ArenaWire.ROOM_FULL;
            }
        }

        private int enterOnline(String name, DataInputStream in) throws IOException {
            boolean creating = in.readBoolean();
            String requestedCode = creating ? "" : in.readUTF();
            // Register players and close rooms under the same lock. No network I/O holds it.
            synchronized (onlineRooms) {
                if (closed) return ArenaWire.SERVER_BUSY;
                if (!creating) {
                    ArenaWorld destination = onlineRooms.get(requestedCode);
                    if (destination == null) return ArenaWire.ROOM_NOT_FOUND;
                    roomCode = requestedCode;
                    return enter(destination, name);
                }
                if (onlineRooms.size() >= MAX_ONLINE_ROOMS) return ArenaWire.SERVER_BUSY;
                do {
                    roomCode = newRoomCode();
                } while (onlineRooms.containsKey(roomCode));
                int result = enter(new ArenaWorld(), name);
                if (result == ArenaWire.JOINED) {
                    roomOwner = true;
                    onlineRooms.put(roomCode, stage);
                }
                return result;
            }
        }

        private void leaveRoom() {
            if (stage == null) return;
            if (roomOwner) {
                synchronized (onlineRooms) {
                    onlineRooms.remove(roomCode, stage);
                }
                for (Peer peer : peers) {
                    if (peer != this && peer.stage == stage) peer.closeSocket();
                }
            }
            synchronized (stage) {
                joined = false;
                stage.remove(id);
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
