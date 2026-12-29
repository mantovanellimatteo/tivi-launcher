package dev.luma.tv;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** House: the things chosen from Home Assistant as tiles in two rows, four, six or eight to a page. A camera stands over
 *  both rows. With more than fit the widget has pages of its own: Left and Right run through them, and only past the
 *  first or the last do they leave the widget. */
final class HouseWidget extends Widget implements House.Listener {
    static final float PAD=18,GAP=12;
    private static final long CAMERA_EVERY=10000;
    /** Where a thing stands on its page. */
    static final class Place{final String id;final int column,row;final boolean tall;Place(String id,int column,int row,boolean tall){this.id=id;this.column=column;this.row=row;this.tall=tall;}}
    static List<List<Place>> plan=new ArrayList<>();static int columns=3;

    /** Lays out what is chosen. Fewer things than a page holds make a narrower widget. */
    static void plan(SharedPreferences prefs){
        ArrayList<String> items=House.items(prefs);int most=House.size(prefs)/2;
        plan=lay(items,most);columns=most;
        for(int c=2;c<most&&plan.size()==1;c++){List<List<Place>> less=lay(items,c);if(less.size()==1){plan=less;columns=c;break;}}
    }
    /** Each thing takes the first place it fits, along the upper row and then the lower one. */
    static List<List<Place>> lay(List<String> items,int columns){
        List<List<Place>> pages=new ArrayList<>();List<boolean[][]> taken=new ArrayList<>();
        for(String id:items){
            boolean tall=House.kind(id).equals("camera");Place place=null;
            for(int p=0;place==null;p++){
                if(p==pages.size()){pages.add(new ArrayList<>());taken.add(new boolean[2][columns]);}
                boolean[][] t=taken.get(p);
                for(int row=0;row<(tall?1:2)&&place==null;row++)for(int c=0;c<columns&&place==null;c++)if(!t[row][c]&&(!tall||!t[1][c])){place=new Place(id,c,row,tall);t[row][c]=true;if(tall)t[1][c]=true;}
                if(place!=null)pages.get(p).add(place);
            }
        }
        return pages;
    }
    static float width(){return columns==2?424:columns==3?560:WidgetBoard.ROW_W;}

    private final House house;private final ArrayList<String> ids=new ArrayList<>();
    private final ArrayList<FrameLayout> pages=new ArrayList<>();private final ArrayList<ArrayList<Cell>> cells=new ArrayList<>();
    private final View dots;private int page;
    private final Runnable pictures=new Runnable(){public void run(){if(!active)return;for(Cell c:cells.get(page))c.picture();postDelayed(this,CAMERA_EVERY);}};

    HouseWidget(Context context,WidgetBoard.Host host){
        super(context,host,WidgetBoard.width("house"));house=House.get(context);
        float tileW=(w-PAD*2-GAP*(columns-1))/columns,tileH=(WidgetBoard.ROW_H-PAD*2-GAP)/2;int index=0;
        for(List<Place> places:plan){
            FrameLayout sheet=new FrameLayout(context);sheet.setClipChildren(false);sheet.setClipToPadding(false);sheet.setVisibility(pages.isEmpty()?VISIBLE:INVISIBLE);
            addView(sheet,new LayoutParams(-1,-1));pages.add(sheet);ArrayList<Cell> list=new ArrayList<>();cells.add(list);
            for(Place p:places){ids.add(p.id);Cell c=p.tall?new Camera(p.id,tileW,tileH*2+GAP,index++):new Switch(p.id,tileW,tileH,index++);list.add(c);sheet.addView(c.view(),pos(tileW,p.tall?tileH*2+GAP:tileH,PAD+p.column*(tileW+GAP),PAD+p.row*(tileH+GAP)));}
        }
        dots=new View(context){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                int n=pages.size();float d=px(4),step=px(10),x=(getWidth()-(n-1)*step)/2f;
                for(int i=0;i<n;i++){paint.setColor(i==(L.rtl()?n-1-page:page)?Theme.now.primary:ink(0x47));c.drawCircle(x+i*step,getHeight()/2f,d/2,paint);}
            }};
        addView(dots,pos(w,6,0,6)); // at the top: Home's own dots are right under the widget
        dots.setVisibility(pages.size()>1?VISIBLE:GONE);
        house();
    }
    @Override void setActive(boolean value){
        boolean was=active;super.setActive(value);if(value==was)return;removeCallbacks(pictures);
        if(value){house.watch(this,ids);post(pictures);house();}else house.stop(this);
    }
    @Override public void house(){for(ArrayList<Cell> list:cells)for(Cell c:list)c.show();}

    /** Left and Right: along the page, then to the next page, then out of the widget. */
    @Override public View focusSearch(View focused,int direction){
        if(focused!=null&&(direction==FOCUS_LEFT||direction==FOCUS_RIGHT)&&WidgetBoard.isDescendant(this,focused)){
            View next=FocusFinder.getInstance().findNextFocus(this,focused,direction);if(next!=null)return next;
            int step=(direction==FOCUS_RIGHT)!=L.rtl()?1:-1,to=page+step;
            if(to>=0&&to<pages.size()){
                float y=WidgetBoard.centerY(focused);turn(to,step);View best=null;float score=Float.MAX_VALUE;boolean leftmost=direction==FOCUS_RIGHT;
                for(Cell c:cells.get(to)){float x=WidgetBoard.centerX(c.view()),s=(leftmost?x:-x)*2+Math.abs(WidgetBoard.centerY(c.view())-y);if(s<score){score=s;best=c.view();}}
                if(best!=null)return best;
            }
        }
        return super.focusSearch(focused,direction);
    }
    @Override void enter(int direction){
        int to=direction>0?0:pages.size()-1;if(to==page)return;
        for(int i=0;i<pages.size();i++){FrameLayout s=pages.get(i);s.animate().cancel();s.setTranslationX(0);s.setAlpha(1);s.setVisibility(i==to?VISIBLE:INVISIBLE);}
        page=to;dots.invalidate();
    }
    private void turn(int to,int step){
        FrameLayout out=pages.get(page),in=pages.get(to);page=to;dots.invalidate();
        out.animate().cancel();in.animate().cancel();in.setVisibility(VISIBLE);
        if(motion()){
            int side=L.rtl()?-step:step;
            out.animate().translationX(-side*px(28)).alpha(0).setDuration(180).setInterpolator(ease).withLayer().withEndAction(()->{if(pages.get(page)!=out)out.setVisibility(INVISIBLE);out.setTranslationX(0);out.setAlpha(1);}).start();
            in.setTranslationX(side*px(36));in.setAlpha(0);in.animate().translationX(0).alpha(1).setDuration(340).setInterpolator(ease).withLayer().start();
        }else{out.setVisibility(INVISIBLE);in.setTranslationX(0);in.setAlpha(1);}
        removeCallbacks(pictures);postDelayed(pictures,motion()?360:0);
    }

    private interface Cell{View view();void show();void picture();}
    private String[] hero(House.Thing t){
        String detail;
        if(house.status()==House.Status.REFUSED)detail=L.t("Home Assistant no longer knows this TV. Unlink it in Settings → Home, then link it again.");
        else if(house.status()==House.Status.AWAY)detail=L.t("Home Assistant doesn't answer. Luma keeps trying.");
        else detail=says(t);
        return new String[]{"house:"+t.id+":"+detail,t.name.isEmpty()?t.id:t.name,detail};
    }
    private String says(House.Thing t){
        switch(house.status()){case AWAY:case REFUSED:return L.t("Not reachable");case ON:return house.says(t);default:return t.state.isEmpty()?"…":house.says(t);}
    }
    static String glyph(House.Thing t){
        switch(t.kind()){
            case "light":return "light";case "switch":case "fan":return "power";case "cover":return "blind";case "scene":return "sparkle";case "script":return "play";
            case "camera":return "camera";case "climate":return "thermometer";case "lock":case "alarm_control_panel":return "lock";
            case "binary_sensor":switch(t.type()){case "door":case "window":case "garage_door":case "opening":return "door";case "moisture":return "drop";default:return "gauge";}
            default:switch(t.type()){case "temperature":return "thermometer";case "humidity":case "moisture":case "water":return "drop";case "power":case "energy":case "current":case "voltage":case "battery":return "bolt";default:return "gauge";}
        }
    }
    /** Anything but a camera. */
    private final class Switch implements Cell {
        final House.Thing thing;final Tile tile;String shown;
        Switch(String id,float tileW,float tileH,int index){
            thing=house.thing(id);
            tile=new Tile("gauge","",tileW,tileH,index,()->{if(House.press(thing)!=null)house.act(thing,()->Lang.toast(getContext(),"Home Assistant doesn't answer."));}){
                @Override String[] hero(){return HouseWidget.this.hero(thing);}
            };
        }
        public View view(){return tile;}
        public void picture(){}
        public void show(){
            boolean away=house.status()==House.Status.AWAY||house.status()==House.Status.REFUSED,on=!away&&thing.on();String name=thing.name.isEmpty()?thing.id:thing.name,says=says(thing),now=name+"\n"+says+"\n"+on+glyph(thing);
            if(now.equals(shown))return;shown=now;
            tile.glyph.kind(glyph(thing));tile.name.setText(L.v(name));tile.state.setText(L.v(says));tile.setContentDescription(name+", "+says);
            if(on!=tile.on){tile.on=on;tile.paint();}
            if(tile.hasFocus()){String[] h=hero(thing);host.hero(h[0],h[1],h[2]);}
        }
    }
    /** A camera: its picture, renewed now and then while Home shows it. OK opens it on the whole screen. */
    private final class Camera implements Cell {
        final House.Thing thing;final FrameLayout box;final ImageView image;final Glyph glyph;final TextView name;final int width,height;boolean loading;
        Camera(String id,float boxW,float boxH,int index){
            thing=house.thing(id);width=px(boxW);height=px(boxH);
            box=new FrameLayout(getContext());box.setBackground(round(restFill(),16));box.setClipToOutline(true);
            glyph=new Glyph(getContext()).kind("camera").color(ink(0x99));box.addView(glyph,pos(34,34,(boxW-34)/2,(boxH-44)/2));
            image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);box.addView(image,new LayoutParams(-1,-1));
            name=text("",12.5f,Color.WHITE,"sans-serif-medium");name.setGravity(Gravity.BOTTOM);name.setPadding(px(12),0,px(12),px(9));
            name.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0,0xB3000000}));box.addView(name,pos(boxW,44,0,boxH-44));
            GradientDrawable ring=round(0,16);box.setPivotX(width/2f);box.setPivotY(height/2f);
            control(box,index,1.05f,f->{ring.setStroke(px(3),f?focusFill():0);box.setForeground(ring);},()->HouseWidget.this.hero(thing),()->host.camera(thing));
        }
        public View view(){return box;}
        public void show(){String n=thing.name.isEmpty()?thing.id:thing.name;if(!n.contentEquals(name.getText())){name.setText(L.v(n));box.setContentDescription(n);}}
        public void picture(){
            if(loading)return;loading=true;
            WidgetBoard.IO.execute(()->{Bitmap b=house.picture(thing.id,width,height);post(()->{loading=false;if(b!=null)image.setImageBitmap(b);});});
        }
    }
}
