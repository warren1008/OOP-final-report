package arena;

import static arena.TestSupport.*;
import static arena.GuiLifecycleTests.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Standard Swing form actions connected to the HTTP room gateway, not a simulated game transport. */
final class InternetGuiTests {
    static ArenaConnection connection(SnakeArena game) { return (ArenaConnection)get(get(game,"room"),"client"); }
    static InternetRoomDialog dialog(SnakeArena game) {
        return java.util.Arrays.stream(Window.getWindows()).filter(w->w instanceof InternetRoomDialog&&w.isDisplayable()&&w.getOwner()==window(game)).map(w->(InternetRoomDialog)w).findFirst().orElse(null);
    }
    static void open(SnakeArena game) throws Exception {
        ui(()->{SwingUtilities.invokeLater(()->button(window(game).getContentPane(),"用房號跨網路連線").doClick());return null;});
        await(()->ui(()->dialog(game)!=null),"standard remote-room button opens form");
    }
    static void fill(SnakeArena game,String endpoint,String name,boolean owner,String code) {
        InternetRoomDialog form=dialog(game);
        ((JTextField)get(form,"address")).setText(endpoint);((JTextField)get(form,"nickname")).setText(name);
        if(owner)((JPasswordField)get(form,"key")).setText(InternetTests.KEY);
        else {((JRadioButton)get(form,"join")).doClick();((JTextField)get(form,"code")).setText(code);}
        ((JButton)get(form,"enter")).doClick();
    }
    static void captureDialog(InternetRoomDialog form,Path path) throws Exception {
        ui(()->{BufferedImage image=new BufferedImage(form.getWidth(),form.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();form.printAll(g);g.dispose();try{ImageIO.write(image,"png",path.toFile());}catch(Exception e){throw new AssertionError(e);}return null;});
    }
    static void run(Path out) throws Exception {
        Files.createDirectories(out);SnakeArena host=null,guest=null;
        try(var gateway=new InternetRoomServer(new InetSocketAddress("127.0.0.1",0),InternetTests.KEY,1)) {
            String endpoint=InternetTests.url(gateway).toString();host=ui(SnakeArena::new);final SnakeArena owner=host;
            capture(owner,out.resolve("lobby-internet-entry.png"));open(owner);
            captureDialog(ui(()->dialog(owner)),out.resolve("internet-create-form.png"));
            ui(()->{fill(owner,endpoint,"網路房主",true,"");return null;});
            await(()->ui(()->get(owner,"room")!=null&&connection(owner).frame()!=null),"remote create form enters a live game");
            InternetClient ownerClient=ui(()->(InternetClient)connection(owner));
            check(ui(()->((JLabel)get(panel(owner),"roomLabel")).getText().contains(ownerClient.roomCode())),"room code is visible in existing game toolbar");
            guest=ui(SnakeArena::new);final SnakeArena visitor=guest;open(visitor);
            ui(()->{fill(visitor,endpoint,"網路訪客",false,ownerClient.roomCode().toLowerCase(java.util.Locale.ROOT));return null;});
            await(()->ui(()->get(visitor,"room")!=null&&get(visitor,"previous") instanceof FrameState f&&f.snakes().size()==2),"standard join form displays two shared HTTP players");
            capture(owner,out.resolve("internet-host-two.png"));capture(visitor,out.resolve("internet-guest-two.png"));
            InternetClient guestClient=ui(()->(InternetClient)connection(visitor));
            ArenaWorld world=InternetTests.world(gateway,ownerClient.roomCode());
            synchronized(world){InternetTests.safe(world,guestClient.id());WorldFixture.place(world,ownerClient.id(),-600,-500,Math.PI/2,20);}
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().stream().anyMatch(s->s.id()==guestClient.id()&&s.alive()&&s.length()==20)),"controlled live guest receives frame");
            ui(()->{ObserverTests.key(view(visitor),KeyEvent.VK_SPACE,false);return null;});
            await(()->guestClient.frame().snakes().stream().anyMatch(s->s.id()==guestClient.id()&&s.boostHeld()&&s.boosting()),"GUI Space binding reaches shared room");
            ui(()->{for(var listener:view(visitor).getFocusListeners())listener.focusLost(new FocusEvent(view(visitor),FocusEvent.FOCUS_LOST));return null;});
            await(()->guestClient.frame().snakes().stream().anyMatch(s->s.id()==guestClient.id()&&!s.boostHeld()),"GUI focus loss releases remote Space");
            ui(()->{button(window(visitor).getContentPane(),"遊戲狀態").doClick();return null;});
            check(ui(()->((ArenaModel)get(panel(visitor),"model")).listenerCount()==5),"remote mode uses same five real observers");
            capture(visitor,out.resolve("internet-observer.png"));
            ui(()->{SwingUtilities.invokeLater(()->window(owner).dispatchEvent(new WindowEvent(window(owner),WindowEvent.WINDOW_CLOSING)));return null;});
            await(()->ui(()->java.util.Arrays.stream(Window.getWindows()).anyMatch(w->w instanceof JDialog d&&d.isDisplayable()&&d.getTitle().equals("關閉房間"))),"remote owner close asks before disconnecting guests");
            ui(()->{JDialog confirm=(JDialog)java.util.Arrays.stream(Window.getWindows()).filter(w->w instanceof JDialog d&&d.isDisplayable()&&d.getTitle().equals("關閉房間")).findFirst().orElseThrow();button(confirm.getContentPane(),"關閉房間").doClick();return null;});
            await(()->ui(()->!window(owner).isDisplayable()),"confirmed owner game window closes");
            await(()->ui(()->((JLabel)get(panel(visitor),"resultTitle")).getText().equals("連線中斷了")),"remote guest sees normal disconnect view");
            capture(visitor,out.resolve("internet-owner-closed.png"));
            ui(()->{window(visitor).dispatchEvent(new WindowEvent(window(visitor),WindowEvent.WINDOW_CLOSING));return null;});
            await(()->ui(()->!window(visitor).isDisplayable())&&gateway.roomCount()==0&&gateway.sessionCount()==0,"normal remote close releases gateway membership");
        } finally {cleanup(guest);cleanup(host);}
        System.out.println("PASS internet live Swing: standard create/join, room code, two HTTP clients, Space/focus release, Observer, owner close confirmation, guest disconnect and cleanup.");
    }
}
