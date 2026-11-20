import java.nio.file.Path;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** P0 smoke launcher: real production client, timing and TCP; skips only the connection form. */
public class LaunchP0Client {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            SnakeClient client = new SnakeClient(args[0], "127.0.0.1", 12345);
            client.setVisible(true);
            long start = System.nanoTime();
            boolean[] saved = {false};
            Timer timer = new Timer(100, null);
            timer.addActionListener(event -> {
                if (!saved[0] && client.state() != null && client.state().snakes.size() >= 2) {
                    GameState state = client.state();
                    System.out.println("CONNECTED playerId=" + client.playerId() + " players=" + state.snakes.size()
                            + " alive=" + state.snakes.stream().filter(s -> s.alive && s.connected).count()
                            + " finished=" + state.finished + " stateSequence=" + state.stateSequence);
                    try {
                        client.capture(Path.of(args[1]), false);
                        System.out.println("CAPTURE " + args[1]);
                    } catch (Exception error) { error.printStackTrace(); }
                    saved[0] = true;
                }
                if ((System.nanoTime() - start) / 1_000_000 >= 30000) {
                    System.out.println("END connected=" + client.isConnected() + " notice=" + client.noticeCode()
                            + " capturedTwoPlayers=" + saved[0]);
                    timer.stop();
                    client.dispose();
                }
            });
            timer.start();
        });
    }
}
