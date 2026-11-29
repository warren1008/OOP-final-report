package arena;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Review evidence only: exercises the unmodified upstream V3, without Swing or fixtures. */
public final class UpstreamV3Smoke {
    private static int checks;

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        checks++;
        System.out.println("PASS " + description);
    }

    private static void await(BooleanSupplier condition, String description) throws Exception {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
        check(condition.getAsBoolean(), description);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("START " + java.time.OffsetDateTime.now());
        ArenaServer server = new ArenaServer(0);
        List<ArenaClient> clients = new ArrayList<>();
        try {
            ArenaClient first = new ArenaClient("127.0.0.1", server.port(), "審查甲");
            clients.add(first);
            await(() -> first.frame() != null, "one real TCP client receives binary V2-protocol snapshot");
            long tick = first.frame().tick();
            await(() -> first.frame().tick() >= tick + 3, "simulation advances with one player and no READY");
            check(first.frame().radius() == 1050, "upstream continuous-coordinate radius is 1050");
            first.setBoost(true);
            await(() -> first.frame().snakes().stream().anyMatch(s -> s.id() == first.id() && s.boosting()),
                    "BOOST_ON crosses real TCP and appears in authoritative snapshot");
            first.setBoost(false);
            await(() -> first.frame().snakes().stream().anyMatch(s -> s.id() == first.id() && !s.boosting()),
                    "BOOST_OFF crosses real TCP and clears authoritative flag");
            for (int i = 2; i <= 5; i++) clients.add(new ArenaClient("127.0.0.1", server.port(), "Review-" + i));
            await(() -> clients.stream().allMatch(c -> c.frame() != null && c.frame().snakes().size() == 5),
                    "five independent real TCP clients receive five-player snapshot");
            check(clients.stream().map(ArenaClient::id).distinct().count() == 5, "five player IDs are unique");
            EnumSet<FrameState.Kind> kinds = EnumSet.noneOf(FrameState.Kind.class);
            first.frame().food().forEach(p -> kinds.add(p.kind()));
            check(kinds.size() == 6, "snapshot carries all six food kinds (effects not tested)");
            boolean full = false;
            try (ArenaClient sixth = new ArenaClient("127.0.0.1", server.port(), "Review-6")) {
                throw new AssertionError("sixth client unexpectedly admitted");
            } catch (IOException rejected) {
                full = rejected.getMessage().contains("房間已滿");
            }
            check(full, "sixth real TCP client is rejected as room full");
            clients.get(4).close();
            await(() -> first.frame().snakes().size() == 4, "EOF removes disconnected fifth player from snapshot");
            server.close();
            await(() -> first.error() != null, "server shutdown reaches client error state");
            System.out.println("OBSERVED server shutdown: " + first.error());
        } finally {
            for (ArenaClient client : clients) client.close();
            server.close();
        }

        // Separate pure-world observation: no real TCP is claimed for this check.
        ArenaWorld world = new ArenaWorld();
        int id = world.add("World-review");
        int steps = 0;
        while (world.snapshot().snakes().get(0).alive() && steps < 2000) {
            world.step();
            steps++;
        }
        check(!world.snapshot().snakes().get(0).alive(), "world-only: straight-moving solo eventually crashes");
        world.respawn(id);
        check(world.snapshot().snakes().get(0).id() == id && world.snapshot().snakes().get(0).alive(),
                "world-only: dead solo respawns with same identity; this is not a shared new match");
        System.out.println("RESULT " + checks + " review checks passed; no GUI, skill-effect, timeout, or LAN acceptance claimed.");
        System.out.println("END " + java.time.OffsetDateTime.now());
    }
}
