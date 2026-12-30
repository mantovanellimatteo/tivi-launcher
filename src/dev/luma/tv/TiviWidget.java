package dev.luma.tv;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** TiVì's favourite channels (the last ones watched, without favourites) and what is on them now: OK goes straight to
 *  the channel. The list is read when Home returns, when a programme ends and when the favourites change; in between,
 *  only the progress lines move. */
final class TiviWidget extends Widget {
    static final int COLUMNS=4,SLOTS=8;
    static final float PAD=18,GAP=10,TOP=38,TILE_H=63;
    /** Logos already decoded, small: Home rebuilds often. */
    static final android.util.LruCache<String,Bitmap> logos=new android.util.LruCache<String,Bitmap>(2*1024*1024){@Override protected int sizeOf(String key,Bitmap b){return b.getByteCount();}};
    static final class Channel{String link,name,logo,title;long start,stop;
        float progress(){long now=System.currentTimeMillis();return stop>start&&now>=start&&now<stop?(now-start)/(float)(stop-start):-1;}}

    final float tileW=(w-PAD*2-GAP*(COLUMNS-1))/COLUMNS;
    final FrameLayout grid;final TextView empty;
    private final ArrayList<ChannelTile> tiles=new ArrayList<>();
    private String shown;private boolean loading;
    private final Runnable tick=new Runnable(){public void run(){
        if(!active)return;boolean over=false;
        for(ChannelTile t:tiles){t.progress();over|=t.channel.stop>0&&t.channel.stop<=System.currentTimeMillis();}
        if(over)refresh();postDelayed(this,60000);}};

    TiviWidget(Context context,WidgetBoard.Host host){
        super(context,host,WidgetBoard.width("tivi"));
        addView(text("On now in TiVì",12.5f,ink(0x99),"sans-serif-medium"),pos(300,16,PAD+2,14));
        grid=new FrameLayout(context);grid.setClipChildren(false);grid.setClipToPadding(false);addView(grid,new LayoutParams(-1,-1));
        empty=text("Your favourite channels in TiVì will appear here.",13,ink(0x99),"sans-serif");empty.setGravity(Gravity.CENTER);empty.setVisibility(GONE);addView(empty,pos(w-PAD*2,20,PAD,88));
        refresh();
    }
    @Override void setActive(boolean value){super.setActive(value);removeCallbacks(tick);if(value)post(tick);}
    @Override void refresh(){
        if(loading)return;loading=true;final Suite suite=Suite.get(getContext());
        WidgetBoard.IO.execute(()->{
            ArrayList<Channel> list=new ArrayList<>();
            for(JSONObject o:suite.items("channels")){if(list.size()==SLOTS)break;Channel c=new Channel();c.link=Suite.text(o,"link");c.name=Suite.text(o,"name");c.logo=Suite.text(o,"logo");c.title=Suite.text(o,"title");c.start=o.optLong("start");c.stop=o.optLong("stop");list.add(c);}
            post(()->{loading=false;show(list);});
        });
    }
    private void show(ArrayList<Channel> list){
        if(!isAttachedToWindow())return;
        StringBuilder key=new StringBuilder();for(Channel c:list)key.append(c.link).append('|').append(c.name).append('|').append(c.logo).append(';');
        empty.setVisibility(list.isEmpty()?VISIBLE:GONE);
        // The same channels: only the programmes are new, and focus stays where it is.
        if(key.toString().equals(shown)){for(int i=0;i<tiles.size();i++)tiles.get(i).set(list.get(i));return;}
        shown=key.toString();int focused=-1;for(int i=0;i<tiles.size();i++)if(tiles.get(i).hasFocus())focused=i;
        // Focus must not fall to the page's first control while the tiles are replaced.
        ArrayList<ChannelTile> old=new ArrayList<>(tiles);tiles.clear();
        for(int i=0;i<list.size();i++){ChannelTile t=new ChannelTile(list.get(i),i);grid.addView(t,pos(tileW,TILE_H,PAD+(i%COLUMNS)*(tileW+GAP),TOP+(i/COLUMNS)*(TILE_H+GAP)));tiles.add(t);}
        if(focused>=0&&!tiles.isEmpty())tiles.get(Math.min(focused,tiles.size()-1)).requestFocus();
        for(View v:old)grid.removeView(v);
    }

    /** Logos that would vanish on a pale tile. */
    private static final Set<String> white=new HashSet<>();
    /** A clear background, and at least a third of what shows nearly white: TiVì's rule (LogoPlate.kt there). */
    private static boolean white(Bitmap b){
        int w=b.getWidth(),h=b.getHeight(),seen=0,pale=0;int[] pixels=new int[w*h];b.getPixels(pixels,0,w,0,0,w,h);
        for(int p:pixels){if(p>>>24<128)continue;seen++;if(Math.min(p>>16&255,Math.min(p>>8&255,p&255))>205)pale++;}
        return seen>0&&seen<pixels.length*.95&&pale*3>=seen;
    }

    final class ChannelTile extends FrameLayout {
        Channel channel;final ImageView logo;final TextView name,title;final View track,fill;Glyph blank;boolean focused;
        ChannelTile(Channel c,int index){
            super(TiviWidget.this.getContext());channel=c;
            logo=new ImageView(getContext());logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setPadding(px(3),px(3),px(3),px(3));addView(logo,pos(44,44,9,(TILE_H-44)/2));
            name=text("",13.5f,ink(0xF2),"sans-serif-medium");addView(name,pos(tileW-73,17,61,11));
            title=text("",11.5f,ink(0x99),"sans-serif");addView(title,pos(tileW-73,15,61,29));
            track=new View(getContext());addView(track,pos(tileW-73,3,61,49));fill=new View(getContext());fill.setPivotX(L.rtl()?px(tileW-73):0);addView(fill,pos(tileW-73,3,61,49));
            setPivotX(px(tileW/2));setPivotY(px(TILE_H/2));
            control(this,index%COLUMNS,1.05f,f->{focused=f;paint();},()->new String[]{"tivi:"+channel.link,channel.name,detail()},()->{Intent i=Suite.open(channel.link);if(i!=null)host.start(i);});
            set(c);
            Bitmap known=logos.get(c.logo);
            if(known!=null)logo.setImageBitmap(known);
            else {
                Glyph g=blank=new Glyph(getContext()).kind("tv").color(ink(0x80));addView(g,pos(24,24,19,(TILE_H-24)/2));final Context app=getContext().getApplicationContext();final int size=px(40);
                WidgetBoard.IO.execute(()->{Bitmap b=Suite.picture(app,c.logo,size,size);if(b!=null){boolean w=white(b);post(()->{logos.put(c.logo,b);if(w)white.add(c.logo);logo.setImageBitmap(b);removeView(g);paint();});}});
            }
        }
        String detail(){
            if(channel.title.isEmpty())return "OK opens the channel in TiVì.";
            SimpleDateFormat f=new SimpleDateFormat("HH:mm",Lang.locale());return channel.title+" · "+f.format(new Date(channel.start))+" – "+f.format(new Date(channel.stop));
        }
        void set(Channel c){
            boolean news=!c.title.equals(channel.title);channel=c;name.setText(L.v(c.name));title.setText(c.title.isEmpty()?L.t("No guide"):L.v(c.title));setContentDescription(c.name+(c.title.isEmpty()?"":", "+c.title));
            progress();if(news&&focused)host.hero("tivi:"+c.link+c.title,c.name,detail());
        }
        void progress(){float p=channel.progress();track.setVisibility(p<0?INVISIBLE:VISIBLE);fill.setVisibility(track.getVisibility());fill.setScaleX(Math.max(0,p));}
        void paint(){
            setBackground(round(focused?focusFill():restFill(),16));int in=focusInk();
            // White logos, drawn for dark screens, get a dark plate on a pale tile.
            boolean pale=focused?Color.luminance(focusFill())>.4f:light();logo.setBackground(pale&&white.contains(channel.logo)?round(0xFF1C1C22,9):null);
            if(blank!=null)blank.color(focused?Theme.alpha(in,0x80):ink(0x80));
            name.setTextColor(focused?in:ink(0xF2));title.setTextColor(focused?Theme.alpha(in,0xA6):ink(0x99));
            track.setBackground(round(focused?Theme.alpha(in,0x33):ink(0x2E),1.5f));fill.setBackground(round(focused?in:Theme.now.primary,1.5f));
        }
    }
}
