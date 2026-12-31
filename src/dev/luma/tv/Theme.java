package dev.luma.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import java.util.*;

/** The look of the TiVì family: the same themes as the TiVì app (ui/theme/Theme.kt there), under the same ids. Three
 *  flat ones, light or dark, also by the sun; the liquid glass and the set-top box have one version each. */
final class Theme {
    final String id,name;
    /** glass: neutral greys, and slabs with an edge that reflects for what lies over the rest (the bar, menus, panels);
     *  cards are plain, and the focused one lifts and catches the light. beam: a set-top box's menus, with sharp
     *  corners, and the focus is a dark fill in a light frame with two flares. The others are flat. */
    final boolean light,glass,beam;
    final int background,surface,surfaceHigh,primary,onPrimary,text,text2,focusFill,onFocus,bright,onBright;
    private Theme(String id,String name,boolean light,int background,int surface,int surfaceHigh,int primary,int onPrimary,int text,int text2,int focusFill,int onFocus,int bright,int onBright){
        this.id=id;this.name=name;glass=id.equals("vetro");beam=id.equals(BEAM);this.light=light;this.background=background;this.surface=surface;this.surfaceHigh=surfaceHigh;this.primary=primary;this.onPrimary=onPrimary;
        this.text=text;this.text2=text2;this.focusFill=focusFill;this.onFocus=onFocus;this.bright=bright;this.onBright=onBright;
    }
    static final String BEAM="satellite";
    private static final int BEAM_EDGE=0xFF79AEFF;
    static final Theme[] ALL={
        new Theme("viola","Violet",false,0xFF0E0F13,0xFF1A1B22,0xFF262833,0xFFB9A3FF,0xFF21005D,0xFFF1EFF7,0xFFB4B1C0,0xFFF7F4FF,0xFF14121C,0xFF7C4DFF,0xFFFFFFFF),
        new Theme("zucchero","Slate blue",false,0xFF0C1117,0xFF161E28,0xFF202A36,0xFF93B4D8,0xFF0A1E33,0xFFEDF2F7,0xFFAAB6C3,0xFFEAF1F8,0xFF0F1720,0xFF5FB0FF,0xFF041A33),
        new Theme("mattone","Brick",false,0xFF110D0C,0xFF1D1715,0xFF29211F,0xFFE0866A,0xFF3B0E03,0xFFF6EFEC,0xFFBFB2AD,0xFFFCF3EF,0xFF1C110E,0xFFFF6B3D,0xFF2A0A00),
        new Theme("vetro","Liquid glass",false,0xFF0B0B0D,0x33787880,0x4D787880,0xFF5EB0FF,0xFF00182E,0xFFFFFFFF,0xFFBCBCC4,0xFFFFFFFF,0xFF1C1C1E,0xFFD70015,0xFFFFFFFF),
        new Theme(BEAM,"Satellite blue",false,0xFF0F2C9C,0xFF12339F,0xFF1A43BE,0xFFA6D0FF,0xFF04134F,0xFFFFFFFF,0xFFD5E2FF,0xFF051352,0xFFFFFFFF,0xFFE4002B,0xFFFFFFFF),
    };
    /** The light versions, in the order of the first of ALL. */
    private static final Theme[] LIGHT={
        new Theme("viola","Violet",true,0xFFF8F5FF,0xFFFFFFFF,0xFFEAE4F6,0xFF6A4BDB,0xFFFFFFFF,0xFF1B1823,0xFF4A4559,0xFF6A4BDB,0xFFFFFFFF,0xFF7C4DFF,0xFFFFFFFF),
        new Theme("zucchero","Slate blue",true,0xFFF2F6FA,0xFFFFFFFF,0xFFDFE8F1,0xFF34618F,0xFFFFFFFF,0xFF0F1926,0xFF435262,0xFF34618F,0xFFFFFFFF,0xFF0A6FDB,0xFFFFFFFF),
        new Theme("mattone","Brick",true,0xFFFCF6F3,0xFFFFFFFF,0xFFF3E3DC,0xFFA3452A,0xFFFFFFFF,0xFF231511,0xFF5B443C,0xFFA3452A,0xFFFFFFFF,0xFFC9400F,0xFFFFFFFF),
    };
    /** Settings: the theme's id, its mode, and TiVì's own answer to "light now?" with when it came. */
    static final String KEY="theme",MODE="theme_mode",TOLD="theme_light",TOLD_AT="theme_light_at";
    static final String[] MODES={"auto","light","dark"};
    static volatile Theme now=ALL[0];

    /** The theme for a saved id. Three are gone: the nearest one stands for them, as in TiVì, and what is saved stays as
     *  it is. Null for an id from a later version. */
    static String id(String saved){
        String id="azzurro".equals(saved)||"petrolio".equals(saved)?"zucchero":"natale".equals(saved)?"viola":saved;
        for(Theme t:ALL)if(t.id.equals(id))return id;return null;
    }
    static String mode(SharedPreferences prefs){
        String mode=prefs.getString(MODE,"");if(Arrays.asList(MODES).contains(mode))return mode;
        return "azzurro".equals(prefs.getString(KEY,""))?"light":"dark";
    }
    /** Whether the themes with two versions show the light one at this moment. */
    static boolean day(Context c,SharedPreferences prefs){
        String mode=mode(prefs);if(!mode.equals("auto"))return mode.equals("light");
        long now=System.currentTimeMillis(),age=now-prefs.getLong(TOLD_AT,0);
        if(Suite.linked&&age>=0&&age<Suite.PULL)return prefs.getBoolean(TOLD,false);
        Places.Place p=Places.current(c,prefs);
        return p==null?Sun.isUp(now,42,TimeZone.getDefault().getRawOffset()/3600000d*15):Sun.isUp(now,p.lat,p.lon);
    }
    /** The theme to show now. */
    static Theme read(Context c,SharedPreferences prefs){
        String id=id(prefs.getString(KEY,""));Theme t=ALL[0];for(Theme o:ALL)if(o.id.equals(id))t=o;
        return t.version(t.version(true).light&&day(c,prefs));
    }
    /** The light or the dark version; the theme itself where it has only one. */
    Theme version(boolean light){for(Theme t:light?LIGHT:ALL)if(t.id.equals(id))return t;return this;}
    /** The colours of what is always dark: dialogs, and what lies over a picture. */
    static Theme dark(){return now.version(false);}
    /** No glow, no gloss and hardly any shadow. */
    boolean flat(){return !glass&&!beam;}
    /** A shadow's height, in the caller's units. */
    static float lift(float height){return now.flat()?Math.min(height,1):height;}

    static int alpha(int color,int alpha){return color&0x00FFFFFF|alpha<<24;}
    /** light, below: the background on screen is pale and needs dark text. */
    static int ink(boolean light,int alpha){return alpha(light?now.light?now.text:0xFF1D1D1F:now.light?0xFFFFFFFF:now.text,alpha);}
    /** A card or widget at rest. */
    static int card(boolean light){return now.surface;}
    /** A corner's radius, in the caller's units: nearly none in the sharp theme. 24 and more is a panel, which the glass
     *  rounds to its rows' corner plus the margin around them. */
    static float corner(float radius){return now.beam?Math.min(radius,2):radius>=24?radius*(now.glass?1.5f:28/24f):now.glass?radius*1.125f:radius;}
    /** The colour of a frame around what has the focus. */
    static int frame(boolean light){return now.beam?BEAM_EDGE:focus(light);}
    /** Every filled shape of the launcher: its corners, and what the theme adds to a focused control or a dialog. */
    static GradientDrawable shape(int color,float radius,float unit){
        boolean lit=now.beam&&color==now.focusFill;
        boolean slab=now.glass&&color==panel();
        GradientDrawable d=lit?new Beam(unit):slab?new Slab(unit,corner(radius)*unit):new GradientDrawable();d.setColor(color);d.setCornerRadius(Math.round(corner(radius)*unit));
        if(now.beam&&color==panel())d.setStroke(Math.max(1,Math.round(unit)),BEAM_EDGE);
        return d;
    }
    /** A slab of glass in a colour of its own. */
    static GradientDrawable slab(int color,float radius,float unit){GradientDrawable d=new Slab(unit,corner(radius)*unit);d.setColor(color);d.setCornerRadius(Math.round(corner(radius)*unit));return d;}
    /** A frame to lay over a picture that has the focus. */
    static GradientDrawable rim(float radius,float unit,boolean light){
        GradientDrawable d=now.beam?new Beam(unit):now.glass?new Lift(unit,corner(radius)*unit):new GradientDrawable();d.setColor(0);d.setCornerRadius(Math.round(corner(radius)*unit));
        if(now.flat())d.setStroke(Math.round(3*unit),focus(light));
        return d;
    }
    /** The glass's edge: vivid at the top left, hardly there half way, a reflection at the bottom. */
    private static Shader edge(RectF r){
        return new LinearGradient(r.left,r.top,r.left+r.height()*.35f,r.bottom,new int[]{0x9EFFFFFF,0x29FFFFFF,0x1AFFFFFF,0x57FFFFFF},new float[]{0,.35f,.7f,1},Shader.TileMode.CLAMP);
    }
    /** The edge of what is lifted by the focus. */
    private static Shader lit(float top,float bottom){return new LinearGradient(0,top,0,bottom,new int[]{0xFFFFFFFF,0xB8FFFFFF,0xE6FFFFFF},null,Shader.TileMode.CLAMP);}
    /** A slab of glass: its colour, a sheen from above and the edge. GradientDrawable gives the outline, for clipping and
     *  shadows. */
    private static final class Slab extends GradientDrawable {
        private final float radius,line;private final RectF r=new RectF();
        private final Paint sheen=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG);
        Slab(float unit,float radius){this.radius=radius;line=unit;edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(line);}
        @Override protected void onBoundsChange(Rect b){
            super.onBoundsChange(b);r.set(b);
            sheen.setShader(new LinearGradient(0,r.top,0,r.top+r.height()*.35f,0x1AFFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP));edge.setShader(edge(r));
        }
        @Override public void draw(Canvas c){
            super.draw(c);if(r.isEmpty())return;float k=Math.min(radius,Math.min(r.width(),r.height())/2),i=line/2;
            c.drawRoundRect(r,k,k,sheen);c.drawRoundRect(r.left+i,r.top+i,r.right-i,r.bottom-i,k-i,k-i,edge);
        }
    }
    /** The glass theme's focus over a picture: no ring, the card catches the light. A stroke, once set, takes the place
     *  of its edge (an app held in the hand). */
    private static final class Lift extends GradientDrawable {
        private final float radius,line;private final RectF r=new RectF();private boolean stroked;
        private final Paint sheen=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG);
        Lift(float unit,float radius){this.radius=radius;line=2*unit;edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(line);}
        @Override public void setStroke(int width,int color){stroked=color!=now.focusFill;super.setStroke(stroked?width:0,color);invalidateSelf();}
        @Override protected void onBoundsChange(Rect b){
            super.onBoundsChange(b);r.set(b);
            sheen.setShader(new LinearGradient(0,r.top,0,r.top+r.height()*.45f,0x33FFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP));edge.setShader(lit(r.top,r.bottom));
        }
        @Override public void draw(Canvas c){
            super.draw(c);int a=getAlpha();if(r.isEmpty()||a==0)return;float k=Math.min(radius,Math.min(r.width(),r.height())/2),i=line/2;
            sheen.setAlpha(a);c.drawRoundRect(r,k,k,sheen);
            if(!stroked){edge.setAlpha(a);c.drawRoundRect(r.left+i,r.top+i,r.right-i,r.bottom-i,k-i,k-i,edge);}
        }
    }
    /** A light frame with a flare in the middle of its upper and lower sides. */
    private static final class Beam extends GradientDrawable {
        /** Made once, one unit wide, and stretched when drawn: the bar's capsule changes width at every step of its glide. */
        private static final Shader LINE=new LinearGradient(-1,0,1,0,new int[]{0x00FFFFFF,0xFFFFFFFF,0x00FFFFFF},null,Shader.TileMode.CLAMP),
            GLOW=new RadialGradient(0,0,1,0xBFFFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP);
        private final float unit;private final Paint line=new Paint(),glow=new Paint(Paint.ANTI_ALIAS_FLAG);
        Beam(float unit){this.unit=unit;line.setShader(LINE);glow.setShader(GLOW);setStroke(Math.max(1,Math.round(1.5f*unit)),BEAM_EDGE);}
        @Override public void draw(Canvas c){
            super.draw(c);Rect b=getBounds();float half=Math.min(b.width()*.38f,90*unit),round=half*.55f;if(half<=0||getAlpha()==0)return;
            line.setAlpha(getAlpha());glow.setAlpha(getAlpha());
            for(int i=0;i<2;i++){
                c.save();c.translate(b.exactCenterX(),i==0?b.top:b.bottom);
                c.save();c.scale(half,1.5f*unit);c.drawRect(-1,-1,1,1,line);c.restore();
                c.scale(round,round*.16f);c.drawCircle(0,0,1,glow);c.restore();
            }
        }
    }
    /** The ring of a focused pill, drawn inside its edge as TiVì does. Null: none. */
    static android.graphics.drawable.Drawable ring(boolean focused,float unit){
        if(!focused)return null;
        if(now.beam)return rim(0,unit,false);
        final float w=(now.glass?2:3)*unit;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);p.setColor(now.focusFill);
        return new android.graphics.drawable.Drawable(){
            @Override protected void onBoundsChange(Rect b){
                if(now.glass)p.setShader(lit(b.top,b.bottom));
            }
            @Override public void draw(Canvas c){RectF r=new RectF(getBounds());r.inset(w/2,w/2);c.drawRoundRect(r,r.height()/2,r.height()/2,p);}
            @Override public void setAlpha(int a){}
            @Override public void setColorFilter(ColorFilter f){}
            @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        };
    }
    /** A control on a card, a settings row. */
    static int tint(boolean light){return light?0x0F0B1220:now.glass?0x33787880:0x14FFFFFF;}
    /** What is chosen but has not the focus. */
    static int chosen(boolean light){return now.glass?0x52FFFFFF:tint(light);}
    /** How far something has got, on a card: the glass theme leaves the colour to the pictures. */
    static int progress(){return now.glass?0xFFFFFFFF:now.primary;}
    /** The focused control or ring. A dark theme's near-white would vanish on a pale photo: dark there. */
    static int focus(boolean light){return light&&!now.light?0xFF1D1D1F:now.focusFill;}
    static int onFocus(boolean light){return light&&!now.light?0xFFFFFFFF:now.onFocus;}
    /** Menus and dialogs. Always dark, as their text is white in every theme (TiVì does the same over a film). */
    static int panel(){return now.glass?0xF528282B:alpha(dark().surfaceHigh,0xFA);}
    /** A switch: its track and its knob. onFill: the row under it is the focus colour. */
    static int track(Theme t,boolean on,boolean darkInk){return on?t.glass?0xFF30D158:t.primary:darkInk?0x2E0B1220:0x2EFFFFFF;}
    static int knob(Theme t,boolean on){return on?t.glass?0xFFFFFFFF:t.onPrimary:t.light?0xFFFFFFFF:t.text2;}

    /** The background under the screensaver's white clock: a light theme's would hide it. */
    Bitmap night(int w,int h){return version(false).backdrop(w,h);}
    /** The theme's background, as TiVì draws it. */
    Bitmap backdrop(int w,int h){
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(background);
        if(beam){beams(c,w,h);return b;}
        if(!glass)return b;
        // Graphite with a little light above: neutral, so that it leaves the colour to the pictures.
        Paint p=new Paint(Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(0,0,0,h,new int[]{0xFF26272C,0xFF151619,background},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
        p.setShader(new RadialGradient(w*.18f,-h*.1f,w*.6f,0x734A5468,0x004A5468,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
        return b;
    }
    /** The sharp theme's background: a slanting blue, a large round light and three clear circles. */
    private static void beams(Canvas c,int w,int h){
        Paint p=new Paint(Paint.DITHER_FLAG|Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0,0,w,h,new int[]{0xFF0A2186,0xFF173BBB,0xFF2B62EC},new float[]{0,.45f,1},Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
        p.setShader(new LinearGradient(w*.25f,h*.2f,w*.8f,h,0x1CFFFFFF,0x03FFFFFF,Shader.TileMode.CLAMP));c.drawCircle(w*1.02f,h*1.05f,w*.8f,p);p.setShader(null);
        for(float[] o:new float[][]{{.99f,.02f,.13f},{.69f,.17f,.075f},{.77f,.10f,.032f}}){
            p.setStyle(Paint.Style.FILL);p.setColor(0x0BFFFFFF);c.drawCircle(w*o[0],h*o[1],w*o[2],p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w/960f);p.setColor(0x14FFFFFF);c.drawCircle(w*o[0],h*o[1],w*o[2],p);
        }
    }
    /** A small picture of the theme, as in TiVì's Appearance settings: a card, a button and a line of text. */
    Bitmap picture(int w,int h){
        Bitmap b=backdrop(w,h);Canvas c=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);float u=w/112f,y=(h-36*u)/2,k=beam?2:glass?12:8;
        p.setColor(surfaceHigh);c.drawRoundRect(8*u,y,52*u,y+36*u,k*u,k*u,p);
        p.setColor(primary);c.drawRoundRect(68*u,y+8*u,104*u,y+22*u,Math.min(k,7)*u,Math.min(k,7)*u,p);
        p.setColor(alpha(text,0xB3));c.drawRoundRect(82*u,y+29*u,104*u,y+35*u,Math.min(k,3)*u,Math.min(k,3)*u,p);
        return b;
    }
}
