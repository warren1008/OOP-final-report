package arena;

/** Optional real public HTTPS probe. No room password, token or room code is written to output. */
public final class InternetPublicProbe {
    static FrameState.Snake me(InternetClient client) {return client.frame().snakes().stream().filter(s->s.id()==client.id()).findFirst().orElseThrow();}
    static void await(java.util.function.BooleanSupplier test,String description,InternetClient... clients) throws Exception {
        long until=System.nanoTime()+12_000_000_000L;
        while(!test.getAsBoolean()&&System.nanoTime()<until){
            for(var c:clients)if(c.error()!=null)throw new AssertionError(description+": "+c.error());
            Thread.sleep(30);
        }
        if(!test.getAsBoolean())throw new AssertionError(description);
        System.out.println("PASS public HTTPS: "+description);
    }
    public static void main(String[] args) throws Exception {
        String url=System.getenv("ARENA_PUBLIC_URL"),key=System.getenv("ARENA_CREATE_KEY");
        if(url==null||!url.startsWith("https://")||key==null)throw new IllegalArgumentException("Set private test environment first");
        long started=System.nanoTime();
        try(var owner=InternetClient.connect(url,"Public-Host",true,"",key.toCharArray());
            var guest=InternetClient.connect(url,"Public-Guest",false,owner.roomCode(),new char[0])) {
            await(()->owner.frame()!=null&&guest.frame()!=null&&owner.frame().snakes().size()==2&&guest.frame().snakes().size()==2,"two real clients join through the public HTTPS hostname",owner,guest);
            if(!me(guest).alive()){guest.respawn();await(()->me(guest).alive(),"guest can respawn through public HTTPS",owner,guest);}
            guest.steer(me(guest).angle()+.7);guest.setBoost(true);
            await(()->me(guest).boostHeld(),"remote Space press is acknowledged in authoritative snapshot",owner,guest);
            guest.setBoost(false);await(()->!me(guest).boostHeld(),"remote Space release is acknowledged",owner,guest);
            long first=guest.frame().tick();
            for(int i=0;i<60;i++){
                for(var c:new InternetClient[]{owner,guest}){
                    if(c.error()!=null)throw new AssertionError(c.error());
                    if(me(c).alive())c.steer(me(c).angle()+.2);else c.respawn();
                }
                Thread.sleep(150);
            }
            if(guest.frame().tick()<=first)throw new AssertionError("public frames stopped");
            System.out.println("PASS public HTTPS: repeated steering, respawn and advancing frames during nine-second exercise");
            owner.close();await(()->guest.error()!=null,"owner close disconnects public guest");
        }
        System.out.println("RESULT public HTTPS completed in "+java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)+" ms; this is not a physical two-network group test.");
    }
}
