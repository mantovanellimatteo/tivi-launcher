package dev.luma.tv;

import android.content.*;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** The link with the TiVì app on the same TV (its SuiteProvider, which answers only this launcher): one theme for both,
 *  the favourite channels and what is on them, the latest films and series for the screensaver, and the house's network
 *  share. The share is set up in TiVì alone: the launcher hands TiVì its settings, TiVì replicates them with its own, and
 *  its address and password never come here. Without TiVì, or with a version that has no link, nothing changes. */
final class Suite {
    static final String TIVI="com.iptvapp.tv",SHARE="share_sync";
    private static final String AUTHORITY="com.iptvapp.tv.suite";
    private static final Uri ROOT=Uri.parse("content://"+AUTHORITY);
    static final long PULL=15*60000L;
    /** Settings kept the same on every TV. Not here: what depends on the TV itself (animations, updates,
     *  language). A TV still on 1.1 shares more; those settings are left alone. */
    static final String[] KEYS={"clock","sound","order","hidden","widget_order","widget_off","home_layout","home_app_size","home_app_rows","home_app_order","place_pinned",House.ITEMS,House.SIZE,Saver.MINUTES};

    /** What changed, told on the main thread. */
    interface Listener{void suiteChanged(boolean look);void channelsChanged();}

    private static Suite instance;
    static synchronized Suite get(Context c){if(instance==null)instance=new Suite(c.getApplicationContext());return instance;}
    /** TiVì answered: its channels can be on Home. Remembered, so Home is laid out right from the first frame. */
    static volatile boolean linked;
    /** TiVì has a share set up and on. */
    volatile boolean share;

    private final Context app;private final SharedPreferences prefs,book;
    private final Handler main=new Handler(Looper.getMainLooper());
    /** Answers from the TV itself, and the slow trips to the share, each in order. */
    private final ExecutorService quick=thread("Luma suite"),slow=thread("Luma suite share");
    private long pulled=-PULL;private boolean watching;Listener listener;
    private static ExecutorService thread(String name){return Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,name);t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY+1);return t;});}
    /** Held here: SharedPreferences keeps its listeners weakly. */
    private final SharedPreferences.OnSharedPreferenceChangeListener changes=(p,key)->{if(key!=null&&Arrays.asList(KEYS).contains(key))changed();};
    private final Runnable push=()->pull();

    private Suite(Context c){
        app=c;prefs=c.getSharedPreferences("luma",Context.MODE_PRIVATE);book=c.getSharedPreferences("luma_suite",Context.MODE_PRIVATE);
        linked=book.getBoolean("linked",false);share=book.getBoolean("share",false);
        prefs.registerOnSharedPreferenceChangeListener(changes);
    }

    /** Home is in front: reads what changed in TiVì, and now and then on the other TVs. */
    void refresh(){
        watch();quick.execute(this::exchange);
        if(SystemClock.elapsedRealtime()-pulled>=PULL)pull();
    }
    /** A setting changed here. Several in a row make one trip to the share. */
    private void changed(){quick.execute(this::exchange);main.removeCallbacks(push);main.postDelayed(push,3000);}
    private void pull(){
        pulled=SystemClock.elapsedRealtime();
        slow.execute(()->{if(share&&call("sync",null)!=null)quick.execute(this::exchange);});
    }
    /** False for a theme newer than the TiVì on this TV, which would turn it down: TiVì lists the ones it has. */
    boolean knows(Theme t){return !linked||t==Theme.now||!t.id.equals(Theme.BEAM)||book.getString("themes","").contains(","+t.id+",");}
    /** Light, dark or by the sun can be chosen here: always without TiVì, else if its version has them. */
    boolean modes(){return !linked||book.getBoolean("modes",false);}
    /** The theme and the mode chosen here, for TiVì too (null: not touched). Kept until TiVì has them. */
    void look(String id,String mode){
        SharedPreferences.Editor e=book.edit();if(id!=null)e.putString("theme_out",id);if(mode!=null)e.putString("mode_out",mode);e.apply();changed();
    }

    private void watch(){
        if(watching)return;
        try{
            app.getContentResolver().registerContentObserver(ROOT,true,new ContentObserver(main){@Override public void onChange(boolean self,Uri uri){
                if(uri!=null&&"/channels".equals(uri.getPath())){if(listener!=null)listener.channelsChanged();}else quick.execute(Suite.this::exchange);}});
            watching=true;
        }catch(RuntimeException ignored){/* no such provider yet */}
    }
    private Bundle call(String method,String arg){
        ProviderInfo info=app.getPackageManager().resolveContentProvider(AUTHORITY,0);
        if(info==null||!TIVI.equals(info.packageName))return null;
        // Unstable: TiVì ending (an update, say) must not take Home with it.
        try(ContentProviderClient tivi=app.getContentResolver().acquireUnstableContentProviderClient(ROOT)){return tivi==null?null:tivi.call(method,arg,null);}
        catch(Exception e){return null;}
    }

    private void hand(String method,String key){
        String out=book.getString(key,null);if(out!=null&&call(method,out)!=null&&out.equals(book.getString(key,null)))book.edit().remove(key).apply();
    }
    /** Hands TiVì what changed here and takes what is newer there. On `quick` only. */
    private void exchange(){
        hand("theme","theme_out");hand("themeMode","mode_out");
        Bundle state=call("state",null);
        boolean now=state!=null,look=now!=linked;
        // TiVì not answering just now is not TiVì gone.
        if(!now&&linked&&app.getPackageManager().resolveContentProvider(AUTHORITY,0)!=null)return;
        linked=now;share=now&&state.getBoolean("share");book.edit().putBoolean("linked",linked).putBoolean("share",share).putString("themes",now?","+state.getString("themes","")+",":"").apply();
        if(now){
            String theme=state.getString("theme","");
            // A TiVì before the light versions says nothing of the mode: its themes are dark, but for one.
            String mode=state.getString("themeMode");book.edit().putBoolean("modes",mode!=null).apply();
            if(mode==null)book.edit().remove("mode_out").apply();
            if(!book.contains("theme_out")&&!book.contains("mode_out")&&Theme.id(theme)!=null){
                String was=Theme.mode(prefs);SharedPreferences.Editor e=prefs.edit().putString(Theme.KEY,theme);
                if(mode==null)e.remove(Theme.MODE).remove(Theme.TOLD_AT);
                else e.putString(Theme.MODE,mode).putBoolean(Theme.TOLD,state.getBoolean("themeLight")).putLong(Theme.TOLD_AT,System.currentTimeMillis());
                e.apply();look|=Theme.read(app,prefs)!=Theme.now||!was.equals(Theme.mode(prefs));
            }
            if(prefs.getBoolean(SHARE,true))try{look|=merge(new JSONObject(state.getString("launcher","{}")));}catch(JSONException|RuntimeException e){Diag.warn("Suite","settings not merged: "+e.getClass().getSimpleName());}
        }
        if(look){main.post(()->{if(listener!=null)listener.suiteChanged(true);});}
    }
    /** Setting by setting the latest choice wins. The book holds each value as last seen and when it was chosen, so a
     *  change made here shows by itself; a value never chosen since the link began counts as the oldest. */
    private boolean merge(JSONObject there)throws JSONException{
        JSONObject send=new JSONObject();SharedPreferences.Editor in=prefs.edit(),notes=book.edit();boolean taken=false;Map<String,?> all=prefs.getAll();
        for(String key:KEYS){
            String mine=encode(all.get(key));boolean known=book.contains("at_"+key);long at=book.getLong("at_"+key,0);
            JSONObject o=there.optJSONObject(key);long theirs=o==null?0:o.optLong("at");
            if(known&&!Objects.equals(mine,book.getString("v_"+key,null)))at=Math.max(System.currentTimeMillis(),at+1);
            else if(!known){if(mine==null&&o==null)continue;at=o==null?1:0;}
            if(theirs>at){String value=o.isNull("value")?null:o.getString("value");if(!Objects.equals(value,mine)){if(!decode(in,key,value))continue;taken=true;}mine=value;at=theirs;}
            else if(at>theirs)send.put(key,new JSONObject().put("value",mine==null?JSONObject.NULL:mine).put("at",at));
            notes.putString("v_"+key,mine).putLong("at_"+key,at);
        }
        notes.apply();if(taken)in.apply(); // the notes first: the change below then reads as already known
        if(send.length()>0&&call("merge",send.toString())!=null&&share){main.removeCallbacks(push);main.postDelayed(push,3000);}
        return taken;
    }
    private static String encode(Object v){
        if(v instanceof String)return "s:"+v;if(v instanceof Integer)return "i:"+v;if(v instanceof Boolean)return "b:"+v;
        if(v instanceof Set){ArrayList<String> list=new ArrayList<>();for(Object o:(Set<?>)v)list.add(String.valueOf(o));Collections.sort(list);return "l:"+new JSONArray(list);}
        return null;
    }
    /** False for a value of another kind than ours: a later version's, left alone. */
    private boolean decode(SharedPreferences.Editor e,String key,String v)throws JSONException{
        if(v==null){e.remove(key);return true;}
        boolean number=Arrays.asList("home_layout","home_app_size","home_app_rows","home_app_order",House.SIZE,Saver.MINUTES).contains(key),
            flag=Arrays.asList("clock","sound").contains(key),list=key.equals("hidden");
        if(v.length()<2)return false;String body=v.substring(2);
        switch(v.substring(0,2)){
            case "i:":if(!number)return false;try{e.putInt(key,Integer.parseInt(body));}catch(NumberFormatException x){return false;}return true;
            case "b:":if(!flag)return false;e.putBoolean(key,Boolean.parseBoolean(body));return true;
            case "l:":{if(!list)return false;JSONArray a=new JSONArray(body);HashSet<String> set=new HashSet<>();for(int i=0;i<a.length();i++)set.add(a.getString(i));e.putStringSet(key,set);return true;}
            case "s:":if(number||flag||list)return false;e.putString(key,body);return true;
            default:return false;
        }
    }

    /** "channels" or "recent". Blocks; empty without TiVì. */
    ArrayList<JSONObject> items(String what){
        ArrayList<JSONObject> out=new ArrayList<>();Bundle b=call(what,null);
        if(b!=null)try{JSONArray a=new JSONArray(b.getString("items","[]"));for(int i=0;i<a.length();i++)out.add(a.getJSONObject(i));}catch(JSONException ignored){}
        return out;
    }
    /** Opens a channel. Only TiVì's own links, and only in TiVì. */
    static Intent open(String link){return link==null||!link.startsWith("tivi://")?null:new Intent(Intent.ACTION_VIEW,Uri.parse(link)).setPackage(TIVI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);}
    /** optString gives "null" for a null. */
    static String text(JSONObject o,String key){return o.isNull(key)?"":o.optString(key).trim();}

    /** A picture from the network no smaller than width by height, or null. Blocks. */
    static Bitmap picture(Context c,String link,int width,int height){
        if(!link.startsWith("http"))return null;
        try{
            byte[] data=UpNextWidget.read(c,link);BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,o);
            int sample=1;while(o.outWidth/(sample*2)>=width&&o.outHeight/(sample*2)>=height)sample*=2;
            o=new BitmapFactory.Options();o.inSampleSize=sample;return BitmapFactory.decodeByteArray(data,0,data.length,o);
        }catch(Exception|OutOfMemoryError e){return null;}
    }
}
