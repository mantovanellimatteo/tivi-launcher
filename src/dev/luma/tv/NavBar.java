package dev.luma.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.*;
import android.view.animation.PathInterpolator;
import java.util.List;

/** TiVì's top bar: the logo and the pages as icons, Settings at the far end. One capsule glides under the highlighted
 *  page, which opens to show its name while the one it left closes. Positions are worked out here for every step, so a
 *  frame moves three small views without laying out Home. */
final class NavBar extends ViewGroup {
    static final float H=46;
    /** The glass around the pages, and around Settings, reaches this far beyond them; the bar leaves the room for it,
     *  as what is drawn outside a view may be cut. */
    static final float PAD=5;
    private static final long MILLIS=450;
    private static final PathInterpolator EASE=new PathInterpolator(.25f,.1f,.25f,1f);

    /** A page of the bar: its icon, and its name as far as it is open. */
    static final class Tab extends View {
        final Drawable icon;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final CharSequence label;final float unit;
        float open;private int color;
        Tab(Context c,int icon,CharSequence label,float unit){
            super(c);this.unit=unit;this.label=label;this.icon=c.getDrawable(icon).mutate();
            paint.setTextSize(15*unit);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            setFocusable(true);setFocusableInTouchMode(true);setSoundEffectsEnabled(false);setContentDescription(label);
            if(android.os.Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false);
        }
        int width(float open){return Math.round(50*unit+(paint.measureText(label,0,label.length())+9*unit)*open);}
        int color(){return color;}
        void color(int value){if(color!=value){color=value;icon.setTint(value);invalidate();}}
        @Override public boolean hasOverlappingRendering(){return false;}
        @Override protected void onDraw(Canvas c){
            boolean rtl=L.rtl();int s=Math.round(24*unit),pad=Math.round(13*unit),x=rtl?getWidth()-pad-s:pad,y=(getHeight()-s)/2;
            icon.setBounds(x,y,x+s,y+s);icon.draw(c);
            float shown=Math.max(0,(open-.3f)/.7f);if(shown<=0)return;
            paint.setColor(color);paint.setAlpha(Math.round(Color.alpha(color)*Math.min(1,shown)));
            float from=rtl?pad:x+s+9*unit,to=rtl?x-9*unit:getWidth()-pad;
            c.save();c.clipRect(rtl?from-pad:from,0,rtl?to:to+pad,getHeight());paint.setTextAlign(rtl?Paint.Align.RIGHT:Paint.Align.LEFT);
            c.drawText(label,0,label.length(),rtl?to:from,getHeight()/2f-(paint.ascent()+paint.descent())/2,paint);c.restore();
        }
    }

    private final float unit;
    private final List<Tab> tabs;private final Drawable logo;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Room at the far end for the clock. */
    private int end;
    private int target=-1,fill;
    private float capX=Float.NaN,capW,fromX,fromW,shade,fromShade,toShade;
    private int fromFill;private final float[] fromOpen;private final int[] fromColor,toColor;
    private long started;private boolean moving;
    private final android.animation.ArgbEvaluator argb=new android.animation.ArgbEvaluator();

    NavBar(Context c,float unit,List<Tab> tabs){
        super(c);this.unit=unit;this.tabs=tabs;logo=c.getDrawable(R.drawable.tivi_logo).mutate();
        fromOpen=new float[tabs.size()];fromColor=new int[tabs.size()];toColor=new int[tabs.size()];
        setWillNotDraw(false);setClipChildren(false);for(Tab t:tabs)addView(t);
    }
    void clock(boolean shown){int e=shown?Math.round(62*unit):0;if(e!=end){end=e;if(getWidth()>0){place();snap();}}}
    /** Around the focused capsule, in the theme that has one. */
    private Drawable frame;
    void theme(){frame=null;logo.setColorFilter(Theme.now.glass?0xFFFFFFFF:Theme.now.primary,PorterDuff.Mode.MULTIPLY);slabs();invalidate();}

    /** Where a tab starts when the tabs are open by these amounts; Settings, the last, sits at the far end. */
    private int x(int index,float[] open){
        int last=tabs.size()-1;
        if(index==last)return getWidth()-end-tabs.get(last).width(open[last]);
        int x=Math.round(63*unit);
        for(int i=0;i<index;i++)if(tabs.get(i).getVisibility()!=GONE)x+=tabs.get(i).width(open[i]);
        return x;
    }
    /** Called whenever the tabs move, for what stands beside Settings. */
    Runnable placed;
    /** How far Settings reaches from the bar's far end, clock included. */
    int settingsReach(){Tab t=tabs.get(tabs.size()-1);return end+t.width(t.open);}
    private void place(){
        int pad=Math.round(PAD*unit),high=getHeight()-2*pad;
        float[] open=new float[tabs.size()];for(int i=0;i<open.length;i++)open[i]=tabs.get(i).open;
        for(int i=0;i<open.length;i++){Tab t=tabs.get(i);int w=t.width(open[i]),x=x(i,open);if(L.rtl())x=getWidth()-x-w;
            t.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(high,MeasureSpec.EXACTLY));
            t.layout(x,pad,x+w,pad+high);t.invalidate();}
        if(placed!=null)placed.run();
    }
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),MeasureSpec.getSize(h));}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){place();if(changed)snap();}

    /** Moves the capsule to a tab. -1: it fades where it is, and appears again under the next tab: the focus is on one
     *  of the round buttons beside the pages. focused: solid, with a shadow; else a faint one marks the page. */
    void show(int index,boolean focused,int fillColor,int[] textColors,boolean animate){
        boolean same=index==target&&fillColor==fill&&java.util.Arrays.equals(textColors,toColor);
        if(same&&(animate||!moving))return;
        fromX=target<0?Float.NaN:capX;fromW=capW;fromFill=target<0?Theme.alpha(fillColor,0):shown;fromShade=shade;
        for(int i=0;i<tabs.size();i++){fromOpen[i]=tabs.get(i).open;fromColor[i]=tabs.get(i).color();toColor[i]=textColors[i];}
        boolean first=Float.isNaN(capX);target=index;fill=fillColor;toShade=focused?1:0;
        started=SystemClock.uptimeMillis();
        if(!animate||first||getWidth()==0){snap();return;}
        if(!moving){moving=true;postOnAnimation(step);}
    }
    private int shown;
    private void snap(){moving=false;removeCallbacks(step);apply(1);}
    /** Its own clock: like TiVì's bar it glides even where the TV's animations are switched off. */
    private final Runnable step=new Runnable(){public void run(){
        if(!moving)return;float t=Math.min(1,(SystemClock.uptimeMillis()-started)/(float)MILLIS);apply(EASE.getInterpolation(t));
        if(t<1)postOnAnimation(this);else moving=false;
    }};
    private void apply(float f){
        float text=Math.min(1,f*1.5f);
        for(int i=0;i<tabs.size();i++){Tab t=tabs.get(i);float to=i==target?1:0;t.open=f>=1?to:fromOpen[i]+(to-fromOpen[i])*f;t.color(f>=1?toColor[i]:(int)argb.evaluate(text,fromColor[i],toColor[i]));}
        if(getWidth()>0)place();
        if(target>=0&&getWidth()>0){
            float[] end=new float[tabs.size()];end[target]=1;float x=x(target,end),w=tabs.get(target).width(1);if(L.rtl())x=getWidth()-x-w;
            if(f>=1){capX=x;capW=w;}
            else if(Float.isNaN(fromX)){Tab t=tabs.get(target);capX=t.getLeft();capW=t.getWidth();}
            else{capX=fromX+(x-fromX)*f;capW=fromW+(w-fromW)*f;}
        }
        shade=f>=1?toShade:fromShade+(toShade-fromShade)*f;shown=f>=1?fill:(int)argb.evaluate(f,fromFill,fill);invalidate();
    }
    /** Their light runs from top to bottom only, so one of each serves every width while the tabs open. */
    private final Paint slab=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG);
    private void slabs(){
        float top=-PAD*unit,bottom=(H+PAD)*unit;edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(unit);
        slab.setShader(new LinearGradient(0,top,0,bottom,0xB84A4A50,0xB8323236,Shader.TileMode.CLAMP));
        edge.setShader(new LinearGradient(0,top,0,bottom,new int[]{0x80FFFFFF,0x1FFFFFFF,0x14FFFFFF,0x42FFFFFF},new float[]{0,.4f,.75f,1},Shader.TileMode.CLAMP));
    }
    private void slab(Canvas c,View first,View last){
        float pad=PAD*unit,l=Math.min(first.getLeft(),last.getLeft())-pad,r=Math.max(first.getRight(),last.getRight())+pad,b=getHeight()-pad,k=(b+pad)/2,i=unit/2;
        c.drawRoundRect(l,-pad,r,b,k,k,slab);c.drawRoundRect(l+i,-pad+i,r-i,b-i,k-i,k-i,edge);
    }
    @Override protected void onDraw(Canvas c){
        // The tabs are drawn next on the same canvas, and have their own place already.
        int pad=Math.round(PAD*unit);c.save();c.translate(0,pad);paint(c,pad);c.restore();
    }
    private void paint(Canvas c,int pad){
        if(Theme.now.glass){View last=tabs.get(tabs.size()-1),page=null;for(Tab t:tabs)if(t!=last&&t.getVisibility()!=GONE)page=t;if(page!=null)slab(c,tabs.get(0),page);slab(c,last,last);}
        float h=getHeight()-2*pad,round=Theme.now.beam?2*unit:h/2;
        int lh=Math.round(34*unit),lw=Math.round(39.2f*unit),lx=L.rtl()?getWidth()-lw:0,ly=Math.round((h-lh)/2);logo.setBounds(lx,ly,lx+lw,ly+lh);logo.draw(c);
        if(Color.alpha(shown)==0||Float.isNaN(capX))return;
        // A soft shadow made of stacked halos: a real one is worked out again at every step of the glide.
        // The others have a mere line of it, attached to the capsule.
        if(shade>0&&!Theme.now.beam){paint.setColor(Theme.alpha(0xFF000000,Math.round(41*shade)));c.drawRoundRect(capX,unit,capX+capW,h+unit,round,round,paint);}
        else if(shade>0){paint.setColor(Theme.alpha(0xFF000000,Math.round(19*shade)));for(int k=1;k<=5;k++){float g=k*2.5f*unit;c.drawRoundRect(capX-g,-g+4*unit,capX+capW+g,h+g+4*unit,g,g,paint);}}
        paint.setColor(shown);c.drawRoundRect(capX,0,capX+capW,h,round,round,paint);
        if(shade>0&&Theme.now.beam){if(frame==null)frame=Theme.rim(0,unit,false);frame.setBounds(Math.round(capX),0,Math.round(capX+capW),Math.round(h));frame.setAlpha(Math.round(255*shade));frame.draw(c);}
    }
}
