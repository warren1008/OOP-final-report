package arena;

import java.util.function.BooleanSupplier;

final class TestSupport {
    static int checks;
    static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        checks++;
    }
    interface Checked { void run() throws Exception; }
    static void rejects(Class<? extends Throwable> expected, Checked task, String description) throws Exception {
        try { task.run(); }
        catch (Throwable error) {
            if (!expected.isInstance(error)) throw new AssertionError(description, error);
            checks++; return;
        }
        throw new AssertionError(description+" did not reject");
    }
    static void await(BooleanSupplier condition, String description) throws Exception {
        long end=System.nanoTime()+3_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime()<end) Thread.sleep(10);
        check(condition.getAsBoolean(), description);
    }
}
