package dev.luma.tv;

import android.graphics.*;

/** The look of the TiVì family: the same seven colour themes as the TiVì app (ui/theme/Theme.kt there), under the same
 *  ids. Settings → Theme picks one; Home's background is the theme's own. */
final class Theme {
    final String id,name;
    final boolean light,glass;
    final int background,surface,surfaceHigh,primary,onPrimary,text,text2,focusFill,onFocus,bright,onBright;
    /** Soft patches of colour on the background (Glass and Christmas): x, y and radius as fractions, then the colour. */
    private final float[][] blobs;private final int[] blobColors;
    private Theme(String id,String name,boolean light,boolean glass,int background,int surface,int surfaceHigh,int primary,int onPrimary,int text,int text2,int focusFill,int onFocus,int bright,int onBright,float[][] blobs,int... blobColors){
        this.id=id;this.name=name;this.light=light;this.glass=glass;this.background=background;this.surface=surface;this.surfaceHigh=surfaceHigh;this.primary=primary;this.onPrimary=onPrimary;
        this.text=text;this.text2=text2;this.focusFill=focusFill;this.onFocus=onFocus;this.bright=bright;this.onBright=onBright;this.blobs=blobs;this.blobColors=blobColors;
    }
    static final Theme[] ALL={
        new Theme("viola","Purple",false,false,0xFF0E0F13,0xFF1A1B22,0xFF262833,0xFFB9A3FF,0xFF21005D,0xFFF1EFF7,0xFFB4B1C0,0xFFF7F4FF,0xFF14121C,0xFF9B6BFF,0xFFFFFFFF,new float[0][]),
        new Theme("azzurro","Light and blue",true,false,0xFFF3F6FA,0xFFFFFFFF,0xFFE4EBF4,0xFF0A7CFF,0xFFFFFFFF,0xFF0E1726,0xFF4A5668,0xFF0A7CFF,0xFFFFFFFF,0xFF00B2FF,0xFFFFFFFF,new float[0][]),
        new Theme("zucchero","Sugar paper",false,false,0xFF0C1117,0xFF161E28,0xFF202A36,0xFF93B4D8,0xFF0A1E33,0xFFEDF2F7,0xFFAAB6C3,0xFFEAF1F8,0xFF0F1720,0xFF5FB0FF,0xFF041A33,new float[0][]),
        new Theme("petrolio","Black and teal",false,false,0xFF000000,0xFF0A0E0F,0xFF131A1B,0xFF3FAEB5,0xFF001A1C,0xFFECEFEF,0xFFA6AFB0,0xFFE6F3F4,0xFF041314,0xFF19D3DA,0xFF002224,new float[0][]),
        new Theme("mattone","Brick",false,false,0xFF110D0C,0xFF1D1715,0xFF29211F,0xFFE0866A,0xFF3B0E03,0xFFF6EFEC,0xFFBFB2AD,0xFFFCF3EF,0xFF1C110E,0xFFFF6B3D,0xFF2A0A00,new float[0][]),
        new Theme("vetro","Glass",false,true,0xFF080A16,0x14FFFFFF,0x1FFFFFFF,0xFF9AD8FF,0xFF00263D,0xFFF6F8FF,0xFFC6CCDC,0xEBFFFFFF,0xFF0A0F24,0xFFFFA24C,0xFF2A1200,
            new float[][]{{.12f,.08f,.55f},{.92f,.18f,.50f},{.70f,1f,.60f},{.05f,.95f,.40f}},0xFF3B2B9E,0xFF0E6E8C,0xFF6A1F7A,0xFF123E6B),
        new Theme("natale","Christmas",false,false,0xFF05130C,0xFF0D2318,0xFF153222,0xFFE6C36A,0xFF2B1D00,0xFFF8F3E6,0xFFC9CDBB,0xFFF4E2A8,0xFF1C1505,0xFFC8262E,0xFFFFFFFF,
            new float[][]{{.10f,.05f,.55f},{.95f,.20f,.50f},{.72f,1f,.55f},{.02f,.95f,.40f}},0xFF8A1520,0xFF0F6A3A,0xFF7A5A12,0xFF6E0F18),
    };
    static final String KEY="theme";
    static volatile Theme now=ALL[0];
    static boolean known(String id){for(Theme t:ALL)if(t.id.equals(id))return true;return false;}
    static int index(String id){for(int i=0;i<ALL.length;i++)if(ALL[i].id.equals(id))return i;return 0;}

    static int alpha(int color,int alpha){return color&0x00FFFFFF|alpha<<24;}
    /** light, below: the background on screen is pale and needs dark text. */
    static int ink(boolean light,int alpha){return alpha(light?now.light?now.text:0xFF1D1D1F:now.light?0xFFFFFFFF:now.text,alpha);}
    /** A card or widget at rest. */
    static int card(boolean light){return now.surface;}
    /** Its hairline: the glass theme's light edge. */
    static int edge(boolean light){return now.glass?0x3DFFFFFF:0;}
    /** The ring of a focused pill, drawn inside its edge as TiVì does; the glass theme has a thin one at rest too. Null: none. */
    static android.graphics.drawable.Drawable ring(boolean focused,float unit){
        if(!focused&&!now.glass)return null;
        final float w=(focused?3:1)*unit;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);p.setColor(now.focusFill);
        return new android.graphics.drawable.Drawable(){
            @Override protected void onBoundsChange(Rect b){
                if(now.glass)p.setShader(new LinearGradient(b.left,b.top,b.right,b.bottom,focused?new int[]{0xF2FFFFFF,0x8CFFFFFF,0xBFFFFFFF}:new int[]{0x61FFFFFF,0x1AFFFFFF,0x33FFFFFF},null,Shader.TileMode.CLAMP));
            }
            @Override public void draw(Canvas c){RectF r=new RectF(getBounds());r.inset(w/2,w/2);c.drawRoundRect(r,r.height()/2,r.height()/2,p);}
            @Override public void setAlpha(int a){}
            @Override public void setColorFilter(ColorFilter f){}
            @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        };
    }
    /** A control on a card, a settings row. */
    static int tint(boolean light){return light?0x0F0B1220:0x14FFFFFF;}
    /** The focused control or ring. A dark theme's near-white would vanish on a pale photo: dark there. */
    static int focus(boolean light){return light&&!now.light?0xFF1D1D1F:now.focusFill;}
    static int onFocus(boolean light){return light&&!now.light?0xFFFFFFFF:now.onFocus;}
    /** Menus and dialogs. Always dark, as their text is white in every theme (TiVì does the same over a film). */
    static int panel(){return now.light?0xFA162032:now.glass?0xF0141828:alpha(now.surfaceHigh,0xFA);}
    /** A switch: its track and its knob. onFill: the row under it is the focus colour. */
    static int track(boolean on,boolean darkInk){return on?now.primary:darkInk?0x2E0B1220:0x2EFFFFFF;}
    static int knob(boolean on){return on?now.onPrimary:now.light?0xFFFFFFFF:now.text2;}

    /** The background under the screensaver's white clock: a light theme's would hide it. */
    Bitmap night(int w,int h){Bitmap b=backdrop(w,h);if(light)b.eraseColor(0xFF162032);return b;}
    /** The theme's background, as TiVì draws it. */
    Bitmap backdrop(int w,int h){
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(background);
        Paint p=new Paint(Paint.DITHER_FLAG);float r=Math.max(w,h);
        for(int i=0;i<blobs.length;i++){float[] o=blobs[i];p.setShader(new RadialGradient(o[0]*w,o[1]*h,o[2]*r,alpha(blobColors[i],0x8C),alpha(blobColors[i],0),Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);}
        return b;
    }
    /** A small picture of the theme, as in TiVì's Appearance settings: a card, a button and a line of text. */
    Bitmap picture(int w,int h){
        Bitmap b=backdrop(w,h);Canvas c=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);float u=w/112f,y=(h-36*u)/2;
        p.setColor(surfaceHigh);c.drawRoundRect(8*u,y,52*u,y+36*u,8*u,8*u,p);
        p.setColor(primary);c.drawRoundRect(68*u,y+8*u,104*u,y+22*u,7*u,7*u,p);
        p.setColor(alpha(text,0xB3));c.drawRoundRect(82*u,y+29*u,104*u,y+35*u,3*u,3*u,p);
        return b;
    }
}
