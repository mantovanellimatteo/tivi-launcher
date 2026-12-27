package dev.luma.tv;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** TiVì's screensaver: the latest films and series added there, full screen, with the time and the weather. Without
 *  TiVì, the launcher's own photographs. Home shows it after the minutes chosen in Settings; SaverDream makes it the
 *  whole TV's. */
final class Saver extends FrameLayout {
    static final String MINUTES="saver_minutes";
    static final int[] CHOICES={0,2,5,10,15,30};
    static int minutes(SharedPreferences p){return p.getInt(MINUTES,5);}
    private static final long SLIDE=12000,FADE=1800,WEATHER=30*60000L;
    private static final int BW=1280,BH=720;
    /** Small shifts of the clock, one a minute, so it never marks the screen. */
    private static final int[][] DRIFT={{0,0},{-12,6},{-24,0},{-12,-6},{0,8},{-18,10},{-6,-4}};

    private final float unit;private final SharedPreferences prefs;private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Luma screensaver");t.setPriority(Thread.MIN_PRIORITY+1);return t;});
    private static final PathInterpolator EASE=new PathInterpolator(.4f,0,.2f,1);
    /** soft is the same picture, tiny and blurred: slides change through it, so no two sharp pictures ever overlap. */
    private final class Slide{Bitmap picture,blur;final ImageView sharp=layer(),soft=layer();View info;}
    private final ArrayList<JSONObject> items=new ArrayList<>();private int next;
    private Slide current,previous;private long fadeStart;private boolean running;
    private final LinearLayout corner,days;private final TextView time,date,temp,sky;private final Glyph glyph;private final FrameLayout pictures;

    Saver(Context c){
        super(c);prefs=c.getSharedPreferences("luma",Context.MODE_PRIVATE);unit=c.getResources().getDisplayMetrics().widthPixels/960f;setBackgroundColor(Color.BLACK);
        pictures=new FrameLayout(c);addView(pictures,new LayoutParams(-1,-1));
        corner=new LinearLayout(c);corner.setOrientation(LinearLayout.VERTICAL);corner.setGravity(Gravity.END);
        LayoutParams p=new LayoutParams(-2,-2,Gravity.TOP|Gravity.END);p.topMargin=px(40);p.setMarginEnd(px(56));addView(corner,p);
        time=text("",88,0xFFFFFFFF,"sans-serif-light");corner.addView(time,below(0));date=text("",20,0xD9FFFFFF,"sans-serif-medium");corner.addView(date,below(4));
        LinearLayout now=new LinearLayout(c);now.setGravity(Gravity.CENTER_VERTICAL);glyph=new Glyph(c).color(Color.WHITE);now.addView(glyph,new LinearLayout.LayoutParams(px(38),px(38)));
        temp=text("",40,Color.WHITE,"sans-serif-light");LinearLayout.LayoutParams t=new LinearLayout.LayoutParams(-2,-2);t.setMarginStart(px(10));now.addView(temp,t);corner.addView(now,below(18));
        sky=text("",15,0xCCFFFFFF,"sans-serif");corner.addView(sky,below(4));days=new LinearLayout(c);corner.addView(days,below(14));
    }
    private int px(float v){return Math.round(v*unit);}
    private LinearLayout.LayoutParams below(float top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.topMargin=px(top);return p;}
    private TextView text(CharSequence s,float size,int color,String family){
        TextView t=Lang.text(getContext());t.setText(s);t.setTextColor(color);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size));t.setIncludeFontPadding(false);
        t.setTypeface(family.equals("bold")?Typeface.create("sans-serif",Typeface.BOLD):Typeface.create(family,Typeface.NORMAL));t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    private ImageView layer(){ImageView v=new ImageView(getContext());v.setScaleType(ImageView.ScaleType.FIT_XY);v.setAlpha(0f);return v;}

    void start(){
        if(running)return;running=true;clock.run();weather.run();
        final Context app=getContext().getApplicationContext();
        io.execute(()->{
            ArrayList<JSONObject> found=Suite.get(app).items("recent");
            main.post(()->{if(!running)return;items.addAll(found);next=items.isEmpty()?new Random().nextInt(MainActivity.PHOTOS.length):new Random().nextInt(items.size());load();});
        });
    }
    void stop(){
        running=false;main.removeCallbacksAndMessages(null);removeCallbacks(fade);io.shutdownNow();
        pictures.removeAllViews();current=previous=null;
    }

    /* ---------- Slides ---------- */
    private int misses;
    private void load(){
        final JSONObject item=items.isEmpty()?null:items.get(next%items.size());final int photo=next%MainActivity.PHOTOS.length;next++;
        final Context app=getContext().getApplicationContext();
        io.execute(()->{
            Bitmap out=null,blur=null;
            try{
                if(item==null)out=bake(photo(app,MainActivity.PHOTOS[photo]),true);
                else{
                    String wide=Suite.text(item,"backdrop");Bitmap b=wide.isEmpty()?null:Suite.picture(app,wide,BW*2/3,BH*2/3);boolean landscape=b!=null;
                    if(b==null)b=Suite.picture(app,Suite.text(item,"poster"),200,300);
                    if(b!=null)out=bake(b,landscape);
                }
                if(out!=null)blur=soft(out);
            }catch(RuntimeException|OutOfMemoryError e){out=null;}
            final Bitmap picture=out,small=blur;
            main.post(()->{
                if(!running)return;
                if(picture==null){
                    // None of TiVì's pictures can be read (offline, say): the launcher's own.
                    if(++misses>=items.size())items.clear();main.postDelayed(this::load,500);return;}
                misses=0;show(picture,small,item);
            });
        });
    }
    private static Bitmap photo(Context c,int res){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeResource(c.getResources(),res,o);
        int w=o.outWidth,sample=1;while(w/(sample*2)>=BW)sample*=2;o=new BitmapFactory.Options();o.inSampleSize=sample;o.inScaled=false;return BitmapFactory.decodeResource(c.getResources(),res,o);
    }
    private void show(Bitmap picture,Bitmap blur,JSONObject item){
        previous=current;Slide s=new Slide();s.picture=picture;s.blur=blur;s.sharp.setImageBitmap(picture);s.soft.setImageBitmap(blur);
        pictures.addView(s.soft,new LayoutParams(-1,-1));pictures.addView(s.sharp,new LayoutParams(-1,-1));
        if(item!=null){s.info=info(item);s.info.setAlpha(0);LayoutParams p=new LayoutParams(px(544),-2,Gravity.BOTTOM|Gravity.START);p.setMarginStart(px(56));p.bottomMargin=px(48);pictures.addView(s.info,p);}
        current=s;fadeStart=SystemClock.uptimeMillis();postOnAnimation(fade);
        main.postDelayed(this::load,SLIDE-FADE);
    }
    /** Its own clock, as TiVì's: it fades even where the TV's animations are switched off. */
    private final Runnable fade=new Runnable(){public void run(){
        if(!running||current==null)return;float f=Math.min(1,(SystemClock.uptimeMillis()-fadeStart)/(float)FADE),p=EASE.getInterpolation(f);
        Slide a=previous,b=current;
        if(a==null){set(b.soft,p<1?p:0);set(b.sharp,p);if(b.info!=null)b.info.setAlpha(p);}
        else{
            set(a.soft,p<.6f?1:0);set(a.sharp,1-p/.4f);set(b.soft,p>=1?0:(p-.4f)/.2f);set(b.sharp,(p-.6f)/.4f);
            if(a.info!=null)a.info.setAlpha(Math.max(0,1-p/.4f));if(b.info!=null)b.info.setAlpha(Math.max(0,(p-.6f)/.4f));
        }
        if(f<1){postOnAnimation(this);return;}
        if(a!=null){pictures.removeView(a.soft);pictures.removeView(a.sharp);if(a.info!=null)pictures.removeView(a.info);previous=null;}
    }};
    /** Hidden at 0: a clear full-screen layer still costs the stick a full-screen blend. */
    private static void set(View v,float alpha){alpha=Math.max(0,Math.min(1,alpha));v.setAlpha(alpha);v.setVisibility(alpha==0?INVISIBLE:VISIBLE);}

    private View info(JSONObject o){
        LinearLayout box=new LinearLayout(getContext());box.setOrientation(LinearLayout.VERTICAL);boolean series=o.optBoolean("series");
        TextView kind=text(series?"SERIES · RECENTLY ADDED":"FILM · RECENTLY ADDED",14,Theme.now.bright,"sans-serif-medium");box.addView(kind);
        TextView title=text(L.v(Suite.text(o,"title")),36,Color.WHITE,"bold");title.setSingleLine(false);title.setMaxLines(2);box.addView(title,below(8));
        ArrayList<String> parts=new ArrayList<>();double rating=o.optDouble("rating",0);
        if(rating>0)parts.add("★ "+String.format(Lang.locale(),"%.1f",rating));
        if(o.optInt("year")>0)parts.add(String.valueOf(o.optInt("year")));
        int seasons=o.optInt("seasons"),min=o.optInt("minutes");
        if(series&&seasons>0)parts.add(L.p(seasons,"1 season","{0} seasons"));
        if(!series&&min>0)parts.add(min<60?L.f("{0} min",min):min%60==0?L.f("{0} h",min/60):L.f("{0} h {1} min",min/60,min%60));
        if(!Suite.text(o,"genres").isEmpty())parts.add(Suite.text(o,"genres"));
        String line=String.join("  ·  ",parts);android.text.SpannableString s=new android.text.SpannableString(line);
        if(rating>0)s.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFC107),0,1,0);
        TextView facts=text("",16,0xD9FFFFFF,"sans-serif-medium");facts.setText(s);if(!line.isEmpty())box.addView(facts,below(8));
        String tag=Suite.text(o,"tagline");if(!tag.isEmpty())box.addView(text(L.v(tag),15,0xB3FFFFFF,"sans-serif"),below(8));
        return box;
    }

    /* ---------- Clock and weather ---------- */
    private final Runnable clock=new Runnable(){public void run(){
        if(!running)return;long now=System.currentTimeMillis();Date d=new Date(now);Locale l=Lang.locale();
        time.setText(new SimpleDateFormat("HH:mm",l).format(d));
        String day=new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(l,"EEEEMMMMd"),l).format(d);date.setText(L.v(day.substring(0,1).toUpperCase(l)+day.substring(1)));
        int[] at=DRIFT[(int)(now/60000%DRIFT.length)];corner.setTranslationX((L.rtl()?-1:1)*px(at[0]));corner.setTranslationY(px(at[1]));
        main.postDelayed(this,60000-now%60000+20);
    }};
    private final Runnable weather=new Runnable(){public void run(){
        if(!running)return;forecast();final Context app=getContext().getApplicationContext();
        WidgetBoard.IO.execute(()->{if(WeatherWidget.fetch(app,prefs,false)!=null)main.post(()->{if(running)forecast();});});
        main.postDelayed(this,WEATHER);
    }};
    private void forecast(){
        Places.Place place=Places.current(getContext(),prefs);String raw=prefs.getString("weather_json","");
        // The one Home keeps; an old one says nothing about now.
        boolean ok=place!=null&&!raw.isEmpty()&&WeatherWidget.key(prefs,place).equals(prefs.getString("weather_key",""))&&System.currentTimeMillis()-prefs.getLong("weather_at",0)<3*3600000L;
        if(ok)try{
            JSONObject o=new JSONObject(raw),now=o.getJSONObject("current"),day=o.getJSONObject("daily");int code=now.optInt("weather_code");
            glyph.kind(Glyph.weather(code,now.optInt("is_day",1)==1));temp.setText(Math.round(now.getDouble("temperature_2m"))+"°");sky.setText(Promo.on?L.t(Glyph.weatherName(code)):L.t(Glyph.weatherName(code))+" · "+place.name); // films never show the owner's city
            days.removeAllViews();JSONArray dates=day.getJSONArray("time");SimpleDateFormat in=new SimpleDateFormat("yyyy-MM-dd",Locale.US),name=new SimpleDateFormat("EEE",Lang.locale());String today=in.format(new Date());
            for(int i=0;i<dates.length()&&days.getChildCount()<3;i++){
                if(dates.getString(i).compareTo(today)<=0)continue;
                LinearLayout col=new LinearLayout(getContext());col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
                col.addView(text(L.v(name.format(in.parse(dates.getString(i)))),13,0xBFFFFFFF,"sans-serif-medium"),below(0));Glyph g=new Glyph(getContext()).kind(Glyph.weather(day.getJSONArray("weather_code").optInt(i),true)).color(0xE6FFFFFF);
                LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(px(24),px(24));gp.topMargin=gp.bottomMargin=px(5);col.addView(g,gp);
                col.addView(text(Math.round(day.getJSONArray("temperature_2m_min").getDouble(i))+"° / "+Math.round(day.getJSONArray("temperature_2m_max").getDouble(i))+"°",12,0xCCFFFFFF,"sans-serif-medium"),below(0));
                LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);if(days.getChildCount()>0)p.setMarginStart(px(18));days.addView(col,p);
            }
        }catch(Exception e){ok=false;}
        for(int i=2;i<corner.getChildCount();i++)corner.getChildAt(i).setVisibility(ok?VISIBLE:GONE);
    }

    /* ---------- Pictures, prepared once so that a frame only draws them ---------- */
    /** 16:9, with the shades for the text already in it; a poster stands at the right over its own blur. */
    private static Bitmap bake(Bitmap src,boolean wide){
        Bitmap out=Bitmap.createBitmap(BW,BH,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(out);Paint p=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);c.drawColor(Color.BLACK);RectF all=new RectF(0,0,BW,BH);
        if(wide)crop(c,src,all,p);
        else{
            p.setAlpha(150);crop(c,soft(src),all,p);p.setAlpha(255);
            float k=BW/960f,w=220*k,h=330*k;RectF d=new RectF(BW-80*k-w,(BH-h)/2+20*k,BW-80*k,(BH+h)/2+20*k);Path round=new Path();round.addRoundRect(d,16*k,16*k,Path.Direction.CW);
            c.save();c.clipPath(round);crop(c,src,d,p);c.restore();
        }
        Paint s=new Paint();
        s.setShader(new LinearGradient(0,0,BW,0,new int[]{0xC0000000,0x26000000,0x59000000},new float[]{0,.55f,1},Shader.TileMode.CLAMP));c.drawRect(all,s);
        s.setShader(new LinearGradient(0,BH*.5f,0,BH,0,0xB3000000,Shader.TileMode.CLAMP));c.drawRect(all,s);
        s.setShader(new RadialGradient(BW,0,BW*.42f,0x99000000,0,Shader.TileMode.CLAMP));c.drawRect(all,s);
        return out;
    }
    private static void crop(Canvas c,Bitmap b,RectF d,Paint p){
        float ratio=d.width()/d.height(),w=b.getWidth(),h=b.getHeight();Rect r;
        if(w/h>ratio){float cut=h*ratio;r=new Rect((int)((w-cut)/2),0,(int)((w+cut)/2),(int)h);}else{float cut=w/ratio;r=new Rect(0,(int)((h-cut)/2),(int)w,(int)((h+cut)/2));}
        c.drawBitmap(b,r,d,p);
    }
    /** A tiny blurred copy (three passes of a moving average): drawn large, it stays soft. */
    private static Bitmap soft(Bitmap src){
        int w=160,h=Math.max(1,Math.min(240,w*src.getHeight()/Math.max(1,src.getWidth())));
        Bitmap scaled=Bitmap.createScaledBitmap(src,w,h,true),b=scaled.copy(Bitmap.Config.ARGB_8888,true);int[] a=new int[w*h],t=new int[w*h];b.getPixels(a,0,w,0,0,w,h);
        for(int i=0;i<3;i++){blur(a,t,w,h,1,w);blur(t,a,h,w,w,1);}
        b.setPixels(a,0,w,0,0,w,h);return b;
    }
    /** Averages each line of len pixels, step apart; lines start stride apart. */
    private static void blur(int[] in,int[] out,int len,int lines,int step,int stride){
        final int r=5,n=2*r+1;
        for(int line=0;line<lines;line++){
            int o=line*stride,red=0,green=0,blue=0;
            for(int i=-r;i<=r;i++){int c=in[o+Math.max(0,Math.min(len-1,i))*step];red+=c>>16&255;green+=c>>8&255;blue+=c&255;}
            for(int i=0;i<len;i++){
                out[o+i*step]=0xFF000000|red/n<<16|green/n<<8|blue/n;
                int x=in[o+Math.max(0,i-r)*step],y=in[o+Math.min(len-1,i+r+1)*step];red+=(y>>16&255)-(x>>16&255);green+=(y>>8&255)-(x>>8&255);blue+=(y&255)-(x&255);
            }
        }
    }
}
