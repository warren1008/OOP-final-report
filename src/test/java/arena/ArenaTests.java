package arena;

public final class ArenaTests {
    public static void main(String[] args) throws Exception {
        System.out.println("START Arena V3 "+java.time.OffsetDateTime.now());
        ProtocolTests.run();
        NetworkTests.run();
        WorldTests.run();
        StateTests.run();
        System.out.println("RESULT Arena: "+TestSupport.checks+" checks passed; prototype tests are separate.");
        System.out.println("END "+java.time.OffsetDateTime.now());
    }
}
