package arena;

import java.awt.*;
import java.awt.geom.*;
import java.net.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

final class ArenaPoster extends JPanel {
    private final List<Point2D.Double> trail = new ArrayList<>();
    private String nickname = "";
    ArenaPoster() {
        setOpaque(false);
        Path2D curve = new Path2D.Double();
        curve.moveTo(-57, 458);
        curve.curveTo(48, 457, 162, 419, 140, 350);
        curve.curveTo(117, 286, 171, 244, 222, 264);
        curve.curveTo(287, 287, 291, 360, 373, 360);
        curve.curveTo(470, 360, 482, 279, 416, 211);
        PathIterator it = curve.getPathIterator(null, 0.3);
        double[] pos = new double[6];
        double lastX = 0, lastY = 0, gap = 0;
        while (!it.isDone()) {
            int type = it.currentSegment(pos);
            if (type == PathIterator.SEG_MOVETO) trail.add(new Point2D.Double(pos[0], pos[1]));
            else {
                double length = Point2D.distance(lastX,lastY,pos[0],pos[1]);
                for (double d = 17 - gap; d <= length; d += 17)
                    trail.add(new Point2D.Double(lastX + (pos[0]-lastX)*d/length, lastY+(pos[1]-lastY)*d/length));
                gap = (gap + length) % 17;
            }
            lastX=pos[0]; lastY=pos[1]; it.next();
        }
        trail.add(new Point2D.Double(lastX,lastY));
    }
    void setNickname(String name) { nickname=name.strip(); repaint(); }
    @Override protected void paintComponent(Graphics original) {
        Graphics2D g = (Graphics2D) original.create();
        Theme.smooth(g);
        int w = getWidth(), h = getHeight();
        Shape card = new RoundRectangle2D.Double(0.5,0.5,w-1,h-1,26,26);
        g.clip(card);
        g.setPaint(new GradientPaint(0,0,new Color(0xF1F6E8),w,h,new Color(0xDCEEDC)));
        g.fillRect(0,0,w,h);
        double scale = Math.min(w/580.0, h/465.0);
        double ox = (w - 580*scale) * 0.5, oy = (h - 465*scale) * 0.58;
        int step = Math.max(20,(int)Math.round(31*scale));
        g.setColor(new Color(74,121,87,25));
        for (int x = 12; x < w; x += step) g.drawLine(x,0,x,h);
        for (int y = 12; y < h; y += step) g.drawLine(0,y,w,y);
        Graphics2D a = (Graphics2D) g.create();
        a.translate(ox,oy); a.scale(scale,scale);
        // The edge of the circular playfield sweeps through the far corner.
        a.setStroke(new BasicStroke(2f,0,0,1,new float[]{7,8},0));
        a.setColor(new Color(95,143,110,70));
        a.draw(new Ellipse2D.Double(-385,-150,1040,1040));
        for (int[] cross : new int[][]{{87,174},{338,143},{39,354},{260,411},{544,245}}) {
            a.setColor(new Color(122,157,124,110)); a.setStroke(new BasicStroke(1.5f));
            a.drawLine(cross[0]-4,cross[1],cross[0]+4,cross[1]);
            a.drawLine(cross[0],cross[1]-4,cross[0],cross[1]+4);
        }
        double[][] dots={{62,238,5,1},{101,208,8,3},{291,192,5,2},{540,105,6,4},
                {330,244,8,3},{505,300,7,1},{232,349,6,4},{70,328,6,0},{334,416,5,2},
                {517,388,8,3},{463,439,4,0},{28,112,4,2},{546,190,5,2}};
        for (double[] dot : dots) {
            double x=dot[0],y=dot[1],r=dot[2];
            a.setColor(new Color(42,81,58,20)); a.fill(new Ellipse2D.Double(x-r,y-r+2,2*r,2*r));
            a.setColor(Theme.snake((int)dot[3])); a.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
            a.setColor(new Color(255,255,255,145)); a.fill(new Ellipse2D.Double(x-r*.48,y-r*.6,r*.65,r*.42));
        }
        for (int i=0;i<trail.size();i++) {
            Point2D p=trail.get(i); double r=radius(i);
            a.setColor(new Color(48,85,57,29));
            a.fill(new Ellipse2D.Double(p.getX()-r+2,p.getY()-r+6,r*2,r*2));
        }
        for (int i=0;i<trail.size();i++) {
            Point2D p=trail.get(i); float x=(float)p.getX(), y=(float)p.getY(), r=(float)radius(i);
            a.setPaint(new RadialGradientPaint(x-r*.31f,y-r*.43f,r*1.55f,
                    new float[]{0,.62f,1},new Color[]{new Color(0xFF8766),new Color(0xEF684B),new Color(0xC64633)}));
            a.fill(new Ellipse2D.Double(x-r,y-r,r*2,r*2));
            if (i%3==0 && i<trail.size()-2) {
                a.setColor(new Color(255,209,170,125));
                a.fill(new Ellipse2D.Double(x-r*.30,y-r*.70,5,3));
            }
        }
        Graphics2D face=(Graphics2D)a.create();
        face.translate(416,211); face.rotate(-2.32);
        for(int side : new int[]{-1,1}) {
            face.setColor(new Color(130,66,45,75)); face.fillOval(2,side*16-11,26,24);
            face.setColor(Theme.PAPER); face.fillOval(3,side*16-13,25,24);
            face.setColor(new Color(0x263C32)); face.fillOval(15,side*16-8,11,13);
            face.setColor(Color.WHITE); face.fillOval(20,side*16-6,4,4);
        }
        face.dispose();
        String tag=nickname.isEmpty() ? "你的名字" : nickname;
        a.setFont(Theme.font(14,true));
        FontMetrics fm=a.getFontMetrics(); tag=Theme.fit(tag,fm,145);
        int tw=fm.stringWidth(tag)+24;
        a.setColor(Theme.INK); a.fillRoundRect(412-tw/2,139,tw,29,16,16);
        a.fillPolygon(new int[]{407,417,412},new int[]{166,166,173},3);
        a.setColor(Color.WHITE); a.drawString(tag,412-fm.stringWidth(tag)/2,159);
        a.dispose();
        int inset = Math.max(21,Math.min(40,w/15));
        g.setFont(Theme.font(13,true)); g.setColor(Theme.MUTED);
        g.drawString("場 地 預 覽",inset, inset+6);
        g.setFont(Theme.font(Math.min(44,Math.max(30,w/13)),true)); g.setColor(Theme.INK);
        g.drawString("圓形競技場",inset,inset+59);
        // Compact occupancy tag, styled like a printed ticket.
        int by = h-45;
        g.setColor(new Color(255,254,249,240)); g.fillRoundRect(w-127,by,107,29,29,29);
        g.setColor(Theme.LINE); g.drawRoundRect(w-127,by,107,29,29,29);
        g.setColor(new Color(0x368261)); g.fillOval(w-115,by+10,8,8);
        g.setFont(Theme.font(12,true)); g.setColor(Theme.INK); g.drawString("1–5 人同場",w-100,by+19);
        g.setClip(null); g.setColor(Theme.LINE); g.draw(card);
        g.dispose();
    }
    private double radius(int i) {
        return i==trail.size()-1 ? 30 : 16+11.0*i/(trail.size()-1);
    }
}
