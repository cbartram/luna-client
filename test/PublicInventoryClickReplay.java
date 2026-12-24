import luna.ClientConfigurationFixture;
import java.awt.event.MouseEvent;
import java.io.RandomAccessFile;
import java.util.*;

/**
 * Replays inventory input locally against a supplied revision 377 cache directory.
 * Run with Java 21, a non-headless AWT environment and the cache directory as the first argument.
 * The fixture records packets in memory and opens the cache read-only.
 *
 * @author lare96
 */
public final class PublicInventoryClickReplay {
    static final class Output extends JagBuffer {
        final List<Integer> opcodes = new ArrayList<>();
        Output() { super(new byte[65536]); }
        @Override public void putOpcode(int opcode) { opcodes.add(opcode); putByte(opcode); }
    }
    static final class Game extends client {
        final Output output = new Output();
        final int x, y;
        Game(int scale) {
            clientSize = scale == 0 ? 0 : 1;
            try { clientWidth=scale==0?765:1366; clientHeight=scale==0?503:900; var field=client.class.getDeclaredField("resizableScale"); field.setAccessible(true); field.setInt(this,scale==0?100:scale); var method=client.class.getDeclaredMethod("updateGameArea"); method.setAccessible(true); method.invoke(this); } catch(Exception e) { throw new RuntimeException(e); }
            x = layout.inventory.x + 58;
            y = layout.inventory.y + 224;
            outBuffer = output;
            isLoggedIn = true; awtFocus = true; aBoolean1275 = true;
            anInt1053 = anInt1169 = anInt1089 = anInt988 = anInt1191 = -1;
            walkableInterfaceId = -1; tabId = 3; Arrays.fill(anIntArray1081, -1); anIntArray1081[3] = 3213;
            splitPrivateChat = 0; anInt1300 = 0; mouseRecorder = new MouseRecorder(this);
        }
        @Override public boolean parseIncomingPacket() { return false; }
        @Override public void loadingStages() {}
        @Override public void method36(int i) {}
        @Override public void method152(int i) {}
        @Override public void method100(int i) {}
        @Override public void updateNpcs() {}
        @Override public void method85(int i) {}
        @Override public void updateChatbox() {}
        @Override public void updateMinimapClick() {}
        @Override public void method39(boolean flag) {}
        MouseEvent event(int type, int x, int y, int button) {
            return new MouseEvent(this,type,System.currentTimeMillis(),0,canvasSize().displayX(x),canvasSize().displayY(y),1,false,button);
        }
        void pointer(int x,int y) { mouseMoved(event(MouseEvent.MOUSE_MOVED,x,y,MouseEvent.NOBUTTON)); }
        void press(int x,int y) { mousePressed(event(MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1)); }
        void release(int x,int y) { mouseReleased(event(MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON1)); }
        void rightPress(int x,int y) { mousePressed(event(MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON3)); }
        void rightRelease(int x,int y) { mouseReleased(event(MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON3)); }
        void step() { sampleMouseButtons(); updateMouseInput(); updateGame28((byte)4); }
        void advance(int count) { for(int i=0;i<count;i++) step(); }
        long count(int opcode) { return output.opcodes.stream().filter(v -> v == opcode).count(); }
        void assertPackets(int eats,int equips,int drags,String label) {
            require(count(203)==eats && count(24)==equips && count(123)==drags,label+" -> "+output.opcodes);
        }
    }
    static void require(boolean ok,String message) { if(!ok) throw new AssertionError(message); }
    static JagInterface grid;
    static Game game(int scale,int item) {
        Arrays.fill(grid.itemIds,0); Arrays.fill(grid.itemAmounts,0);
        grid.itemIds[24]=4152; grid.itemAmounts[24]=1; grid.itemIds[25]=item+1; grid.itemAmounts[25]=10;
        return new Game(scale);
    }
    public static void main(String[] args) throws Exception {
        try (var config=ClientConfigurationFixture.install(); var dat=new RandomAccessFile(args[0]+"/main_file_cache.dat","r"); var idx=new RandomAccessFile(args[0]+"/main_file_cache.idx0","r")) {
            client.settings = new ClientSettings();
            FileStore store=new FileStore(1,10000000,dat,idx);
            ItemDefinition.unpack(new Archive(store.get(2)));
            JagInterface.unpack(-845,null,new Archive(store.get(3)),new Archive(store.get(4)));
            grid=JagInterface.forId(3214);
            Archive title=new Archive(store.get(1));
            for(int scale:new int[]{0,100,125,150}) {
                for(int item:new int[]{4561,4151}) {
                    int eats=item==4561?1:0,equips=1-eats;
                    Game g=game(scale,item);
                    for(int dy=0;dy<32;dy++) for(int dx=0;dx<32;dx++) {
                        g.pointer(g.x+dx,g.y+dy); g.updateMouseInput(); g.generateContextOptions(-521);
                        require(g.anIntArray981[g.anInt1183-1]==(eats==1?961:399) && g.anIntArray979[g.anInt1183-1]==25,"slot hit");
                    }
                    for(int[] motion:new int[][]{{0,0},{5,0},{6,0},{0,6},{15,9}}) {
                        g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.pointer(g.x+10+motion[0],g.y+10+motion[1]); g.advance(7); g.release(g.x+10+motion[0],g.y+10+motion[1]); g.step();
                        g.assertPackets(eats,equips,0,"same-slot motion "+Arrays.toString(motion));
                    }
                    g=game(scale,item); g.press(g.x+31,g.y+10); g.step(); g.pointer(g.x+37,g.y+10); g.advance(6); g.release(g.x+37,g.y+10); g.step(); g.assertPackets(eats,equips,0,"six-pixel jitter across cell edge");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.pointer(g.x+16,g.y+10); g.advance(3); g.pointer(g.x+10,g.y+10); g.advance(3); g.release(g.x+10,g.y+10); g.step(); g.assertPackets(eats,equips,0,"same-slot round trip");
                    g=game(scale,item); g.pointer(g.x-1,g.y+10); g.updateMouseInput(); g.generateContextOptions(-521); g.press(g.x+1,g.y+10); g.release(g.x+1,g.y+10); g.advance(2); g.assertPackets(eats,equips,0,"press after stale hover");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.pointer(g.x+52,g.y+10); g.advance(6); g.release(g.x+52,g.y+10); g.step(); g.assertPackets(0,0,1,"intentional drag"); require(grid.itemIds[26]==item+1 && grid.itemIds[25]==0,"local rearrangement");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.release(g.x+52,g.y+10); g.advance(2); g.assertPackets(0,0,1,"quick intentional drag");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.pointer(g.x+52,g.y+10); g.step(); g.pointer(g.x+10,g.y+10); g.step(); g.release(g.x+10,g.y+10); g.step(); g.assertPackets(0,0,0,"cancel genuine drag on source");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.release(g.x+10,g.y+70); g.step(); g.assertPackets(0,0,0,"cancel drag outside");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); grid.itemIds[25]=995+1; g.release(g.x+10,g.y+10); g.step(); g.assertPackets(0,0,0,"source replaced while pressed");
                    g=game(scale,item); g.press(g.x+10,g.y+10); g.step(); g.focusLost(null); g.step(); g.assertPackets(0,0,0,"focus loss cancels pending action");
                }
                Game g=game(scale,4561); g.press(g.x-32,g.y+10); g.step(); g.release(g.x-32,g.y+10); g.press(g.x+10,g.y+10); g.release(g.x+10,g.y+10); g.advance(3); g.assertPackets(1,1,0,"rapid equip then eat, all edges between updates");
                require(g.output.opcodes.indexOf(24)<g.output.opcodes.indexOf(203),"arrival order");
                g=game(scale,4561); g.loginScreenFont=new JagFont(title,"p11_full",false);
                g.rightPress(g.x+10,g.y+10); g.step(); require(g.isContextMenuActive,"right click opened menu"); g.rightRelease(g.x+10,g.y+10); g.step();
                int menuX=g.layout.inventory.x+g.anInt1305+4,menuY=g.layout.inventory.y+g.anInt1306+27;
                g.press(menuX,menuY); g.release(menuX,menuY); g.advance(2); g.assertPackets(1,0,0,"right click then Eat");
                System.out.println("PASS scale="+scale+" hit sweep, edge jitter, stale hover, valid/quick/cancelled drag, stale item, focus loss, rapid gear+food, right click");
            }
        }
    }
}
