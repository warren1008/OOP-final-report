package arena;

public final class ArenaTests {
    public static void main(String[] args) throws Exception {
        System.out.println("START Standalone Arena wire V5 "+java.time.OffsetDateTime.now());
        ProtocolTests.run();
        NetworkTests.run();
        WorldTests.run();
        FoodEffectTests.run(); DualBoostTests.run();
        StateTests.run();
        ObserverTests.run();
        TeachingTests.run();
        ExpansionTests.run();
        IntegrationTests.run();
        if(args.length>0 && args[0].equals("--gui")) GuiLifecycleTests.run(java.nio.file.Path.of(args[1]));
        System.out.println("RESULT Arena: "+TestSupport.checks+" checks passed; standalone current-source tests only.");
        System.out.println("END "+java.time.OffsetDateTime.now());
    }
}
