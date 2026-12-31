package dev.luma.tv;

import android.app.*;
import android.animation.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** An offline, remote-first home screen. No network, analytics, or accessibility service. */
public final class MainActivity extends Activity {
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final ExecutorService appLoader = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<App> apps = new ArrayList<>();
    private final ArrayList<NavBar.Tab> tabs = new ArrayList<>();
    private final ArrayList<Tile> tiles = new ArrayList<>();
    private SharedPreferences prefs;
    private HomeArtCache homeArt;
    private boolean appScanPending;
    private int cachedAppCount;
    private long creationStarted, cachedShelfMillis, scanMillis, wallpaperMillis;private int scannedApps,loadedArt;private long processMillis,createMillis,firstDrawMillis;
    private SonicFeedback sonic;
    private FrameLayout root, content, hero;
    private final ArrayList<Animator> pageAnimations=new ArrayList<>();
    private Wallpaper wallpaper;
    private TextView heroTitle, heroDescription, clock;
    private String heroKey="";
    private boolean holdGreeting;
    private ScrollView scroll;
    /** Home's shelf has more than one row: it clips and scrolls by whole rows. */
    private boolean shelfSteps;
    private LinearLayout rows;
    private String page = "home", selectedPackage = "com.google.android.youtube.tv";
    /** The theme is a light one: text and glyphs are dark. */
    private boolean light;
    private NavBar tabBar;
    /** Home pages of widgets chosen in Settings (WidgetBoard); homePage is the page shown, kept across rebuilds. */
    private WidgetBoard board;
    private int homePage;
    /** Installed apps by package, replaced as a whole on each discovery: widgets read it from their own threads. */
    private volatile Map<String,App> appIndex=Collections.emptyMap();
    private static final String HOME_LAYOUT="home_layout";
    private static final String[] HOME_LAYOUTS={"Full Home","Apps only"};
    private static final int FULL_HOME=0,APPS_ONLY=1;
    private final BroadcastReceiver packages=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            Uri data=intent.getData();if(data==null)return;
            // An update removes and re-adds the package; only the final state matters.
            if(Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())&&intent.getBooleanExtra(Intent.EXTRA_REPLACING,false))return;
            discover();
        }
    };
    private boolean loaded, loading, started, homeGreeting=true;
    private float unit = 1f;
    private int lastDirectionX=1, lastDirectionY=0;
    private String heroPackage="";
    private final android.view.animation.Interpolator ease = new PathInterpolator(.22f,1f,.36f,1f);
    private final android.view.animation.Interpolator drift = new PathInterpolator(.2f,.72f,.25f,1f);
    private final android.view.animation.Interpolator spring = t -> {
        if(t>=1)return 1;
        double time=t*.42,frequency=25,damping=.72;
        double damped=frequency*Math.sqrt(1-damping*damping);
        return (float)(1-Math.exp(-damping*frequency*time)*(Math.cos(damped*time)+damping*frequency/damped*Math.sin(damped*time)));
    };
    private final Runnable clockTick = new Runnable() {
        public void run() {
            if (!started) return;
            if (clock != null) clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            if(page.equals("home")&&heroDescription!=null&&"@greeting".equals(heroKey)&&!today().contentEquals(heroDescription.getText()))heroDescription.setText(today());
            // Sunrise or sunset, for a theme that follows them.
            if(Theme.mode(prefs).equals("auto")&&Theme.read(MainActivity.this,prefs)!=Theme.now){suiteLate=true;if(overlay==null&&moving.isEmpty())applySuite();}
            // Next tick on the minute: the clock and a midnight's new date change on time.
            long ms=System.currentTimeMillis()%60000;handler.postDelayed(this,Math.min(15000,60000-ms+40));
        }
    };
    static final String[] FIRST = {"com.google.android.youtube.tv", "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.spotify.tv.android", "com.google.android.youtube.tvmusic"};

    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Lang.wrap(base));}
    @Override public void onCreate(Bundle state) {
        creationStarted=SystemClock.uptimeMillis();
        super.onCreate(state);
        Diag.init(this);
        prefs = getSharedPreferences("luma", MODE_PRIVATE);
        selectedPackage=firstFavorite();
        homeArt=new HomeArtCache(this);
        // The favourites' cached artwork is read while the shell is built, so it can make Home's first frame.
        discover();
        unit = getResources().getDisplayMetrics().widthPixels / 960f;
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        sonic=new SonicFeedback(this);
        Retired.clean(this,prefs);
        syncLook();
        IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_PACKAGE_ADDED);filter.addAction(Intent.ACTION_PACKAGE_REMOVED);filter.addAction(Intent.ACTION_PACKAGE_CHANGED);filter.addDataScheme("package");
        registerReceiver(packages,filter);
        updater=Updater.get(this);
        suite=Suite.get(this);suite.listener=suiteListener;House.get(this);
        createShell();
        // Back from Settings → Language: the page reopens on the row, now in the new language.
        if(state!=null&&state.getBoolean("luma.language")){showPage("settings",false);controlsFocus(uiLanguageRow);}
        updater.listen(updateListener);
        processMillis=creationStarted-android.os.Process.getStartUptimeMillis();createMillis=SystemClock.uptimeMillis()-creationStarted;
        root.getViewTreeObserver().addOnDrawListener(new ViewTreeObserver.OnDrawListener(){public void onDraw(){
            if(firstDrawMillis!=0)return;firstDrawMillis=SystemClock.uptimeMillis()-creationStarted;
            root.post(()->root.getViewTreeObserver().removeOnDrawListener(this));}});
    }

    @Override protected void onResume() {
        super.onResume();
        started = true;
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        if(loaded && page.equals("home")){selectedPackage=firstFavorite();showGreeting();root.post(()->{holdGreeting=true;focusFirst();});}
        if(loaded)refreshUsage(true);
        if(suiteLate)applySuite();
        // A moment later, so that waking TiVì never competes with Home coming back.
        handler.removeCallbacks(suiteTick);handler.postDelayed(suiteTick,1500);
        used();
        handler.removeCallbacks(homeQuestion);if(!prefs.getBoolean(HOME_ASKED,false))handler.postDelayed(homeQuestion,1200);
        updater.resumeIfAllowed();
        if(board!=null){board.setActive(true);board.refresh();}
    }
    /* ---------- TiVì (Suite) and the screensaver ---------- */
    private Suite suite;
    /** Something new from TiVì or another TV waits for Home to be in front with no dialog open. */
    private boolean suiteLate;
    private final Runnable suiteTick=new Runnable(){public void run(){if(!started)return;suite.refresh();handler.postDelayed(this,Suite.PULL);}};
    private final Suite.Listener suiteListener=new Suite.Listener(){
        public void suiteChanged(boolean look){suiteLate=true;if(started&&overlay==null)applySuite();}
        public void channelsChanged(){if(started&&board!=null)board.refresh();}
    };
    private void applySuite(){
        suiteLate=false;syncLook();wallpaper.draw();
        View f=getCurrentFocus();int row=page.equals("settings")&&f!=null&&content.getTag() instanceof ArrayList?((ArrayList<?>)content.getTag()).indexOf(f):-1;
        boolean bar=focusedTab()>=0;
        showPage(page,row<0&&!bar);if(row>=0)controlsFocus(row);
        saveHomeArt();used();
    }
    private Saver saver;private int saverKey=-1;
    private final Runnable saverTick=()->{if(started&&saver==null&&hasWindowFocus())showSaver();};
    /** The remote was used: the minutes start again. */
    private void used(){handler.removeCallbacks(saverTick);int m=Saver.minutes(prefs);if(started&&m>0)handler.postDelayed(saverTick,m*60000L);}
    private void showSaver(){
        if(saver!=null)return;saver=new Saver(this);saver.setTranslationZ(px(200));root.addView(saver,new FrameLayout.LayoutParams(-1,-1));saver.start();
        // Covered, Home stops drawing: its widgets rest.
        if(board!=null)board.setActive(false);
    }
    private void hideSaver(){
        if(saver==null)return;Saver s=saver;saver=null;s.stop();root.removeView(s);
        if(!started)return;
        if(board!=null){board.setActive(true);board.refresh();}used();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){used();if(saver!=null){if(e.getActionMasked()==MotionEvent.ACTION_DOWN)hideSaver();return true;}return super.dispatchTouchEvent(e);}
    /** The TV's own screensaver is this one. */
    private boolean saverIsTv(){try{String c=Settings.Secure.getString(getContentResolver(),"screensaver_components");return c!=null&&c.startsWith(getPackageName()+"/");}catch(RuntimeException e){return false;}}
    private void tvSaver(){try{startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS));}catch(RuntimeException e){Lang.toast(this,"This can't be opened on this TV.");}}

    @Override protected void onStop(){super.onStop();if(!moving.isEmpty())putDown(false);updater.visible(false);}
    @Override protected void onStart(){super.onStart();updater.visible(true);}

    @Override protected void onPause() {
        super.onPause(); hideSaver(); handler.removeCallbacks(saverTick); handler.removeCallbacks(suiteTick); if(board!=null)board.setActive(false); started = false; handler.removeCallbacks(clockTick);
        if(revealed){content.animate().cancel();content.setAlpha(1);}
        for(Tile tile:tiles) tile.movement.snap();
    }
    @Override protected void onDestroy() { if(suite!=null&&suite.listener==suiteListener)suite.listener=null; if(updater!=null)updater.unlisten(updateListener); try{unregisterReceiver(packages);}catch(IllegalArgumentException ignored){} if(wallpaper!=null)wallpaper.thread.quitSafely();super.onDestroy(); handler.removeCallbacksAndMessages(null); loader.shutdownNow();appLoader.shutdownNow(); if(sonic!=null)sonic.release(); }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // QA and screenshots: --es luma.lang ar|de|…|"" switches the interface language (saved, like Settings → Language).
        String lang=intent.getStringExtra("luma.lang");if(lang!=null){setLanguage(lang);return;}
        // QA: --es luma.update check looks for an update now, as Settings → Check for updates does.
        if("check".equals(intent.getStringExtra("luma.update")))updater.check(true);
        String demo=intent.getStringExtra("luma.demo");if(demo!=null){Promo.on=demo.equals("promo");if(Promo.on)Promo.start(this);board=null;homePage=0;showPage("home",true);} // board=null: start on the first page
        // QA and films: --es luma.apps pkg,pkg,… sets the favourites shown in the promo demo (not saved; "" clears).
        String film=intent.getStringExtra("luma.apps");if(film!=null){Promo.APPS=film.isEmpty()?null:film.split(",");showPage(page,true);}
        String inputs=intent.getStringExtra("luma.inputs");if(inputs!=null){InputsWidget.demo=inputs.equals("demo");showPage(page,true);} // arrives while paused
        if(intent.hasCategory(Intent.CATEGORY_HOME)){
            selectedPackage=firstFavorite();
            homePage=0;
            if(!page.equals("home"))showPage("home",true);
            else {
                if(overlay!=null)closeOverlay(true);
                if(board!=null&&board.index!=0)board.showPage(0);
                showGreeting();
                root.post(()->{holdGreeting=true;focusFirst();});
            }
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        used();
        // The key that ends the screensaver does nothing else, its release included.
        if(saver!=null&&e.getAction()==KeyEvent.ACTION_DOWN){saverKey=e.getKeyCode();hideSaver();return true;}
        if(saverKey==e.getKeyCode()){if(e.getAction()==KeyEvent.ACTION_UP){saverKey=-1;return true;}if(e.getRepeatCount()>0)return true;saverKey=-1;}
        return super.dispatchKeyEvent(e);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(board!=null)board.refresh();
    }

    @Override public void dump(String prefix,FileDescriptor fd,PrintWriter writer,String[] args) {
        super.dump(prefix,fd,writer,args);
        writer.println(prefix+"Luma Home: page="+page+" layout="+homeLayout()+" theme="+Theme.now.id);
        writer.println(prefix+"Luma Home artwork: cachedApps="+cachedAppCount+" shelfReadyMs="+cachedShelfMillis+" scanMs="+scanMillis+" apps="+scannedApps+" newArt="+loadedArt+" wallpaperMs="+wallpaperMillis+" processToCreateMs="+processMillis+" onCreateMs="+createMillis+" firstDrawMs="+firstDrawMillis);
        if(updater!=null){Updater.Release u=updater.update();writer.println(prefix+"Luma updates: mode="+updater.mode()+" phase="+updater.phase()+" progress="+updater.progress()+" update="+(u==null?"-":u.version)+" releases="+updater.releases().size()+" checked="+updater.checkedAt()+" whatsNew="+updater.whatsNewFrom()+" problem="+updater.problem());}
        // QA and support: adb shell dumpsys activity dev.luma.tv/.MainActivity report prints the problem report.
        if(args!=null&&Arrays.asList(args).contains("report"))writer.println(Diag.report(this));
        writer.println(prefix+"Luma language: "+L.code()+" chosen="+(Lang.chosen(this).isEmpty()?"tv":Lang.chosen(this))+" rtl="+L.rtl()+" missing="+L.missing.size()+" loadMs="+Lang.loadMicros/1000f);
        if(args!=null&&args.length>0&&args[0].equals("i18n")){HashSet<String> shown=L.translations();synchronized(L.missing){for(String m:L.missing)if(!shown.contains(m))writer.println(prefix+"  missing: "+m.replace("\n","\\n"));}auditText(root,prefix,writer);}
    }
    private int px(float value) { return Math.round(value * unit); }
    private boolean motion() { return prefs.getBoolean("motion", true) && ValueAnimator.areAnimatorsEnabled(); }
    /** Up to 1.1 there were four; the three without widgets are now one. */
    private int homeLayout(){return prefs.getInt(HOME_LAYOUT,FULL_HOME)==FULL_HOME?FULL_HOME:APPS_ONLY;}
    /* ---------- Home's app shelf: size, rows and order ---------- */
    private static final String APP_SIZE="home_app_size", APP_ROWS="home_app_rows", APP_ORDER="home_app_order";
    /** App size on Home, and how many apps each size fits in a row. Large is the original shelf of six. */
    private static final String[] APP_SIZES={"Large","Medium","Small"};
    private static final int[] APPS_PER_ROW={6,8,10};
    private static final String[] APP_ROW_CHOICES={"One row","All apps"}, APP_ORDERS={"Your order","Most used"};
    private int appSize(){return Math.max(0,Math.min(APP_SIZES.length-1,prefs.getInt(APP_SIZE,0)));}
    private boolean allRows(){return prefs.getInt(APP_ROWS,0)==1;}
    private boolean mostUsed(){return arranged==null&&prefs.getInt(APP_ORDER,0)==1;}
    /** Apps in a row of Home's shelf. */
    private int homeColumns(){return APPS_PER_ROW[appSize()];}
    /** Apps in a row of the page shown: the Apps page keeps six large tiles. */
    private int columns(){return page.equals("home")?homeColumns():6;}
    /** A tile's size against the large one: the row keeps its width, so more apps make every tile smaller. */
    private float tileScale(){int n=columns();return 864f/(n*132+(n-1)*14.4f);}
    /** Time in the foreground over four weeks, by package; null without usage access. Read off the main thread. */
    private volatile Map<String,Long> usage;
    private boolean usageAllowed(){
        try{AppOpsManager ops=(AppOpsManager)getSystemService(Context.APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),getPackageName())==AppOpsManager.MODE_ALLOWED;
        }catch(RuntimeException e){return false;}
    }
    private Map<String,Long> readUsage(){
        if(!usageAllowed())return null;
        try{
            long now=System.currentTimeMillis();HashMap<String,Long> out=new HashMap<>();
            android.app.usage.UsageStatsManager manager=(android.app.usage.UsageStatsManager)getSystemService(Context.USAGE_STATS_SERVICE);
            for(android.app.usage.UsageStats s:manager.queryAndAggregateUsageStats(now-28L*86400000L,now).values())
                if(s.getTotalTimeInForeground()>0)out.put(s.getPackageName(),s.getTotalTimeInForeground());
            // A TV whose clock once ran ahead (a stick that boots before it has the time) files its daily, weekly
            // and monthly stats under those future dates, and the query above finds none of them. The yearly
            // stats still cover now: a longer window, but the right order.
            if(out.isEmpty())for(android.app.usage.UsageStats s:manager.queryUsageStats(android.app.usage.UsageStatsManager.INTERVAL_YEARLY,now-28L*86400000L,now))
                if(s.getTotalTimeInForeground()>0)out.merge(s.getPackageName(),s.getTotalTimeInForeground(),Long::sum);
            return out;
        }catch(RuntimeException e){return null;}
    }
    /** The app Home focuses when it opens: YouTube in the usual order (else the first app), the first app when sorted by use. */
    private String firstFavorite(){return mostUsed()?"":"com.google.android.youtube.tv";}
    /** Most used: reads usage again (Home came back from an app) and reorders the shelf if it changed. */
    private void refreshUsage(boolean resumed){
        if(!mostUsed()){usage=null;return;}
        appLoader.execute(()->{
            Map<String,Long> next=readUsage();
            runOnUiThread(()->{
                if(isDestroyed())return;
                boolean changed=!Objects.equals(next,usage);usage=next;
                if(!changed||!loaded||overlay!=null||!page.equals("home"))return;
                boolean focus=getCurrentFocus() instanceof Tile;
                if(focus&&resumed)selectedPackage=firstFavorite(); // just back on Home: focus stays on the first app
                renderAppShelf(focus);
            });
        });
    }
    private boolean revealed;
    private final Runnable revealUi=()->{
        if(revealed)return;revealed=true;
        for(View v:new View[]{content,tabBar,clock}){v.animate().cancel();if(motion())v.animate().alpha(1).setDuration(200).setInterpolator(ease).start();else v.setAlpha(1);}
    };
    private void sound() { if (prefs.getBoolean("sound", true)) sonic.open(); }
    private void navigationSound(int index) { if(prefs.getBoolean("sound",true))sonic.step((index%6)/5f,lastDirectionX+lastDirectionY); }
    private TextView text(CharSequence value, float size, int color, String family) {
        TextView view = Lang.text(this);
        view.setText(value); view.setTextColor(color);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setTypeface(size>=19&&family.equals("sans-serif-medium")?Typeface.create("sans-serif",Typeface.BOLD):Typeface.create(family, Typeface.NORMAL)); // titles are bold, as in TiVì
        view.setIncludeFontPadding(false);
        return view;
    }
    private FrameLayout.LayoutParams pos(float w, float h, float x, float y) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w < 0 ? (int)w : px(w), h < 0 ? (int)h : px(h));
        lp.setMarginStart(px(x)); lp.topMargin = px(y); return lp;
    }
    private GradientDrawable shape(int color, float radius) {
        return Theme.shape(color,radius,unit);
    }
    /** Text and glyph colour with the given alpha: near-black in a light theme, white elsewhere. */
    private int ink(int alpha){return Theme.ink(light,alpha);}
    /** Unfocused cards: the theme's surface. */
    private int glass(){return Theme.now.surface;}
    private void shadow(TextView t,float radius){if(light||Theme.now.flat())t.setShadowLayer(0,0,0,0);else t.setShadowLayer(px(radius),0,px(1),0x55000000);}
    private void syncLook(){Theme.now=Theme.read(this,prefs);light=Theme.now.light;}
    /** Colours of the parts that stay across pages: tab bar and clock. */
    private void paintChrome(){
        if(tabBar!=null)tabBar.theme();
        if(clock!=null){clock.setTextColor(ink(0xF2));shadow(clock,6);}
    }

    private void createShell() {
        root = new FrameLayout(this); root.setClipChildren(false); root.setClipToPadding(false);
        wallpaper = new Wallpaper(); root.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        content = new FrameLayout(this); content.setClipChildren(false); root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        String[] titles = {"Home", "Apps", "Settings"};
        String[] pages = {"home", "apps", "settings"};
        int[] icons = {R.drawable.nav_home, R.drawable.nav_apps, R.drawable.nav_settings};
        for (int i=0;i<titles.length;i++) {
            final int index=i;
            NavBar.Tab tab = new NavBar.Tab(this, icons[i], L.t(titles[i]), unit);
            tab.setOnClickListener(v -> { sound(); showPage(pages[index], true); });
            // One capsule slides between the pages; leaving the bar it settles, translucent, on the current one.
            tab.setOnFocusChangeListener((v, focus) -> { if(focus) moveTabIndicator(true); else tab.post(()->{ if(focusedTab()<0)moveTabIndicator(true); }); });
            tab.setOnKeyListener((v,key,e) -> {
                if (e.getAction()!=KeyEvent.ACTION_DOWN) return false;
                int side=L.mirror(key)==KeyEvent.KEYCODE_DPAD_LEFT?-1:L.mirror(key)==KeyEvent.KEYCODE_DPAD_RIGHT?1:0;
                // Home's Update button sits between the pages and Settings.
                if (side!=0) { View next=besideTab(index,side); if(next!=null) next.requestFocus(); return true; }
                if (key==KeyEvent.KEYCODE_DPAD_DOWN) {
                    View widget=index==0&&board!=null?board.first():null;
                    if (!page.equals(pages[index])) showPage(pages[index], true); else if(widget!=null)widget.requestFocus();else focusFirst();
                    return true;
                }
                return false;
            });
            tabs.add(tab);
        }
        tabBar = new NavBar(this, unit, tabs); tabBar.placed=this::placePill;
        root.addView(tabBar, pos(864, NavBar.H+2*NavBar.PAD, 48, 13-NavBar.PAD));
        clock = text("", 18, 0xF2FFFFFF, "sans-serif-medium"); clock.setGravity(Gravity.END | Gravity.CENTER_VERTICAL); clock.setLetterSpacing(.01f);
        root.addView(clock, pos(130, 36, 782, 18));
        paintChrome();
        setContentView(root);
        // Home appears with its background, not on black before it: the interface waits for its surface's
        // first picture (a frame or two on a warm start, longer on the first start after an install), at most 1.2 s.
        for(View v:new View[]{content,tabBar,clock})v.setAlpha(0);
        handler.postDelayed(revealUi,1200);
        showPage("home", false);
    }

    private void discover() {
        if(loading){appScanPending=true;return;}
        loading=true;
        boolean readCache=!loaded;
        Map<String,App> reusable=new HashMap<>(appIndex);
        appLoader.execute(() -> {
            long scanStart=SystemClock.uptimeMillis();int art=0;
            ArrayList<App> found = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            PackageManager pm = getPackageManager();
            if(mostUsed())usage=readUsage();
            if(readCache){
                List<App> cached=homeArt.read(pm);
                for(App app:cached)reusable.put(app.pkg,app);
                if(!cached.isEmpty())runOnUiThread(()->{
                    if(isDestroyed())return;
                    cachedAppCount=cached.size();
                    applyAppList(cached,false);
                    cachedShelfMillis=SystemClock.uptimeMillis()-creationStarted;
                });
            }
            for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                    String pkg=info.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || Arrays.asList(STOCK_HOMES).contains(pkg) || !seen.add(pkg)) continue;
                    if (pm.getLaunchIntentForPackage(pkg)==null && pm.getLeanbackLaunchIntentForPackage(pkg)==null) continue;
                    try {
                        long updated=pm.getPackageInfo(pkg,0).lastUpdateTime;
                        String label=info.loadLabel(pm).toString();
                        App known=reusable.get(pkg);
                        if(known!=null&&known.updatedAt==updated&&known.label.equals(label)){found.add(known);continue;}
                        App app = new App(); app.pkg=pkg;app.label=label;app.updatedAt=updated;art++;
                        app.icon=bitmap(info.loadIcon(pm), 120, 120);
                        app.color=colorFor(pkg);
                        app.description=descriptionFor(pkg);
                        app.tag=tagFor(pkg);
                        Drawable banner=info.activityInfo.applicationInfo.loadBanner(pm);
                        if (banner!=null) app.banner=bitmap(banner, 320, 180);
                        found.add(app);
                    } catch (RuntimeException|PackageManager.NameNotFoundException ignored) { /* A package can disappear during an update. */ }
                }
            }
            Collections.sort(found, (a,b)->a.label.compareToIgnoreCase(b.label));
            final long took=SystemClock.uptimeMillis()-scanStart;final int newArt=art;
            runOnUiThread(() -> {
                scanMillis=took;scannedApps=found.size();loadedArt=newArt;
                if (isDestroyed()) return;
                loading=false;
                applyAppList(found,true);
                saveHomeArt();
                if(appScanPending){appScanPending=false;discover();}
            });
        });
    }

    private void applyAppList(List<App> found,boolean complete){
        boolean focus=(!loaded&&tiles.isEmpty())||getCurrentFocus() instanceof Tile;
        apps.clear();apps.addAll(found);
        HashMap<String,App> index=new HashMap<>();
        for(App app:found)index.put(app.pkg,app);
        appIndex=index;
        loaded=complete;
        if(overlay==null&&!page.equals("settings"))renderAppShelf(focus);
    }

    private void saveHomeArt(){
        if(!loaded)return;
        ArrayList<App> favorites=visibleApps(false);
        LinkedHashSet<App> keep=new LinkedHashSet<>(favorites.subList(0,Math.min(Math.max(6,homeColumns()),favorites.size())));
        List<App> snapshot=new ArrayList<>(keep);
        appLoader.execute(()->homeArt.write(snapshot));
    }

    private Bitmap bitmap(Drawable drawable, int w, int h) {
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bitmap); drawable.setBounds(0,0,w,h); drawable.draw(c); return bitmap;
    }
    private ArrayList<String> order() {
        ArrayList<String> ids=new ArrayList<>();
        String saved=arranged!=null?String.join(",",arranged):prefs.getString("order", "");
        if (!saved.isEmpty()) ids.addAll(Arrays.asList(saved.split(",")));
        for (String pkg:FIRST) if (!ids.contains(pkg)) ids.add(pkg);
        for (App app:apps) if (!ids.contains(app.pkg)) ids.add(app.pkg);
        return ids;
    }
    private ArrayList<App> visibleApps(boolean all) {
        if(Promo.on&&Promo.APPS!=null&&!all){ArrayList<App> film=new ArrayList<>();for(String pkg:Promo.APPS){App a=appIndex.get(pkg);if(a!=null)film.add(a);}return film;}
        ArrayList<App> result=new ArrayList<>();
        Set<String> hidden=prefs.getStringSet("hidden", Collections.emptySet());
        for(String id:order()){
            App app=appIndex.get(id);
            if(app!=null&&(all||!hidden.contains(id)))result.add(app);
        }
        // Most used: the order above breaks ties, so unused apps keep the order set with Hold OK.
        Map<String,Long> used=usage;
        if(!all&&mostUsed()&&used!=null)Collections.sort(result,(a,b)->Long.compare(used.getOrDefault(b.pkg,0L),used.getOrDefault(a.pkg,0L)));
        return result;
    }

    private void showPage(String next, boolean focus) {
        String previous=page;
        if(!previous.equals(next)){arranged=null;moving="";arranging=false;}
        boolean transition=loaded && !previous.equals(next) && motion();
        for(Animator animation:pageAnimations)animation.cancel();pageAnimations.clear();
        for(Tile tile:tiles) tile.movement.stop();
        content.animate().cancel();content.setAlpha(revealed?1:0);content.setTranslationX(0);
        if(board!=null)homePage=board.index;
        content.removeAllViews();board=null;content.setTag(null);
        page=next;homeGreeting=page.equals("home");heroPackage=homeGreeting?"@greeting":"";tiles.clear();
        syncLook();paintChrome();
        // Settings fill the screen, as in TiVì: no bar, no clock. Back returns to Home.
        boolean settings=page.equals("settings");if(settings&&!previous.equals("settings")){settingsCategory=0;settingsScroll=null;}
        nav().setVisibility(settings?View.GONE:View.VISIBLE);
        clock.setVisibility(!settings&&prefs.getBoolean("clock", true) ? View.VISIBLE : View.GONE);
        tabBar.clock(clock.getVisibility()==View.VISIBLE);moveTabIndicator(transition);
        if (page.equals("settings")) { settings(focus); animatePage(previous,transition); return; }
        boolean home=page.equals("home");
        hero=new FrameLayout(this){@Override public boolean hasOverlappingRendering(){return false;}};
        heroTitle=text(home ? welcome() : "All your apps", 40, ink(0xFF), "sans-serif-medium");
        heroTitle.setLetterSpacing(-.0125f); heroTitle.setSingleLine(true); heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END); shadow(heroTitle,10);
        hero.addView(heroTitle,pos(home?392:860,54,0,0));
        heroDescription=text(home ? today() : "Everything installed on this TV.", 16, ink(0xB3), "sans-serif");
        heroDescription.setSingleLine(true); heroDescription.setEllipsize(android.text.TextUtils.TruncateAt.END); shadow(heroDescription,8); hero.addView(heroDescription,pos(home?392:860,22,1,60));
        // Without widgets, the greeting moves down to sit just above the favourites and the space above it stays open.
        ArrayList<ArrayList<String>> layout=home&&homeLayout()==FULL_HOME?WidgetBoard.pages(prefs,InputsWidget.available(this,prefs)):new ArrayList<>();
        content.addView(hero,pos(864,88,48,home?(!layout.isEmpty()?96:272):100));
        heroKey=home?"@greeting":"";
        updatePill=null;updatePillKey=null;filmPill=null;if(home){syncFilmPill();syncUpdatePill();}
        if(home&&!layout.isEmpty()){
            board=new WidgetBoard(this,boardHost,layout,homePage);homePage=board.index;
            content.addView(board,pos(WidgetBoard.W,WidgetBoard.H,0,0));
            board.setActive(started);
        }
        // Stacked rows on Home scroll a whole row at a time (Tile's focus), not just enough to show the focused tile.
        scroll=new ScrollView(this){@Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect){return shelfSteps?0:super.computeScrollDeltaToGetChildRectOnScreen(rect);}}; scroll.setFillViewport(false); scroll.setClipChildren(false); scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false); scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rows=new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false); rows.setClipToPadding(false);
        rows.setPadding(px(48),px(home?16:10),px(48),px(30));
        scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        // The frame clips the shelf when Home stacks rows (see renderAppShelf): a ScrollView is clipped by its parent.
        FrameLayout shelf=new FrameLayout(this); shelf.setTag("scroll-frame"); shelf.setClipChildren(false);
        shelf.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        content.addView(shelf,pos(960, home ? 150 : 330,0,home ? 388 : 200));
        renderAppShelf(focus);
        animatePage(previous,transition);
    }

    private void renderAppShelf(boolean focus){
        boolean home=page.equals("home");
        ArrayList<App> list=visibleApps(!home);
        int columns=columns();float k=tileScale();
        int count=home&&!allRows()?Math.min(columns,list.size()):list.size();
        if(count>0&&tiles.size()==count){
            boolean same=true;
            for(int i=0;i<count;i++)if(tiles.get(i).app!=list.get(i)){same=false;break;}
            if(same)return;
        }
        for(Tile tile:tiles)tile.movement.stop();
        rows.removeAllViews();tiles.clear();
        // Rows that scroll away must not draw over the widgets above: Home clips its shelf once it has more than one
        // row, and scrolls by whole rows so none is left cut in half at the top. The rows' padding leaves room for
        // the focused tile's lift.
        boolean stacked=home&&count>columns;shelfSteps=stacked;
        ((ViewGroup)scroll.getParent()).setClipChildren(stacked);
        // Room under the last row, so it too can scroll to the top of the shelf (150 high on Home).
        rows.setPadding(rows.getPaddingLeft(),rows.getPaddingTop(),rows.getPaddingRight(),px(stacked?Math.max(30,150-16-(76*k+36)):30));
        if (!loaded && list.isEmpty()) {
            rows.addView(text("Finding your apps…",15,ink(0xBB),"sans-serif"));
        } else if (list.isEmpty()) {
            rows.addView(text("Your home is empty. Find your apps in the Apps tab.",15,ink(0xBB),"sans-serif"));
        } else {
            for (int start=0;start<count;start+=columns) {
                LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false); row.setClipToPadding(false); row.setGravity(Gravity.TOP);
                for (int i=start;i<Math.min(start+columns,count);i++) {
                    App app=list.get(i); Tile tile=new Tile(app,i,columns,k);
                    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(px(132*k),px(76*k+32));
                    if (i>start) tp.setMarginStart(px(14.4f*k));
                    row.addView(tile,tp); tiles.add(tile);
                }
                rows.addView(row,new LinearLayout.LayoutParams(-1,px(76*k+36)));
            }
        }
        if(focus){
            // The window's first focus goes to the favourite at once (not to the first focusable in the tree), and the greeting stays: on a cold start this ran half a second later and flipped the title.
            holdGreeting=page.equals("home");
            Tile target=focusTarget();if(target!=null)target.setFocusedByDefault(true);
            root.post(()->{holdGreeting=page.equals("home");if(holdGreeting)showGreeting();focusFirst();});
        }
    }

    private void animatePage(String previous,boolean transition) {
        if(!transition)return;
        int before=previous.equals("home")?0:previous.equals("apps")?1:2;
        int after=page.equals("home")?0:page.equals("apps")?1:2;
        float direction=after>=before?1:-1;
        // Animate real element bounds rather than blending two full-screen textures.
        // This preserves the soft page entrance within a small TV chip's fill-rate budget.
        ArrayList<View> entering=new ArrayList<>();
        for(int i=0;i<content.getChildCount();i++)if(!(content.getChildAt(i) instanceof ScrollView)&&!"scroll-frame".equals(content.getChildAt(i).getTag()))entering.add(content.getChildAt(i));
        if(page.equals("settings")) {
            Object tag=content.getTag();if(tag instanceof ArrayList)for(Object row:(ArrayList<?>)tag)if(row instanceof View&&((View)((View)row).getParent()).getVisibility()==View.VISIBLE)entering.add((View)row);
        } else {
            for(int i=0;i<rows.getChildCount();i++)if(rows.getChildAt(i) instanceof TextView)entering.add(rows.getChildAt(i));
            entering.addAll(tiles);
        }
        for(int i=0;i<entering.size();i++) {
            View view=entering.get(i);float offset="still".equals(view.getTag())?0:px(16)*direction*(L.rtl()?-1:1);
            view.setAlpha(0);view.setTranslationX(offset);
            ObjectAnimator fade=ObjectAnimator.ofFloat(view,View.ALPHA,0,1);fade.setDuration(270);
            ObjectAnimator slide=ObjectAnimator.ofFloat(view,View.TRANSLATION_X,offset,0);slide.setDuration(340);
            AnimatorSet set=new AnimatorSet();set.playTogether(fade,slide);set.setInterpolator(ease);set.setStartDelay(Math.min(i,5)*10);
            pageAnimations.add(set);set.start();
        }
    }

    private Tile focusTarget(){for(Tile tile:tiles)if(tile.app.pkg.equals(selectedPackage))return tile;return tiles.isEmpty()?null:tiles.get(0);}
    private void focusFirst() {
        Tile target=focusTarget();if(target==null)return;
        // Already focused: no focus change will come to use up holdGreeting, and the next move would keep the greeting.
        if(target.hasFocus()){holdGreeting=false;return;}
        target.requestFocus();
    }
    /* ---------- Language ---------- */
    private int uiLanguageRow;private boolean languageChanged;
    private String languageName(){String c=Lang.chosen(this);int i=Arrays.asList(L.CODES).indexOf(c);return i<0?"Same as the TV":L.NAMES[i];}
    private void languageMenu(){
        CharSequence[] items=new CharSequence[L.CODES.length+1];items[0]="Same as the TV";
        for(int i=0;i<L.NAMES.length;i++)items[i+1]=L.v(L.NAMES[i]);
        menu("Language",items,Arrays.asList(L.CODES).indexOf(Lang.chosen(this))+1,choice->setLanguage(choice==0?"":L.CODES[choice-1]));
    }
    /** Saves the language and rebuilds the screen in it; "" follows the TV. */
    private void setLanguage(String code){
        if(!code.isEmpty()&&!Arrays.asList(L.CODES).contains(code))return;
        String before=L.code();prefs.edit().putString(Lang.KEY,code).apply();Lang.init(this);
        if(before.equals(L.code())){if(page.equals("settings")){showPage("settings",false);controlsFocus(uiLanguageRow);}return;}
        languageChanged=page.equals("settings");recreate();
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("luma.language",languageChanged);}
    /** The chevron after a settings value, pointing the way the row reads (Android TV draws "›" unmirrored in Arabic). */
    /** QA (dumpsys … i18n): text that does not fit its view, and on non-Latin languages Latin text, likely untranslated. */
    private void auditText(View v,String prefix,PrintWriter w){
        if(v==null||v.getVisibility()!=View.VISIBLE)return;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)auditText(g.getChildAt(i),prefix,w);return;}
        if(!(v instanceof TextView)||v instanceof EditText)return;
        TextView t=(TextView)v;android.text.Layout l=t.getLayout();String s=t.getText().toString();if(l==null||s.trim().isEmpty())return;
        boolean cut=false;for(int i=0;i<l.getLineCount();i++)if(l.getEllipsisCount(i)>0)cut=true;
        int room=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom();if(l.getHeight()>room+2)cut=true;
        int width=t.getWidth()-t.getCompoundPaddingLeft()-t.getCompoundPaddingRight();if(l.getLineCount()==1&&l.getLineWidth(0)>width+2)cut=true;
        boolean latin=!"en fr es pt-BR pt-PT it de nl pl cs tr".contains(L.code())&&s.matches("(?s).*[A-Za-z]{3,}.*");
        if(cut||latin)w.println(prefix+"  "+(cut?"cut":"latin")+": "+s.replace("\n","\\n")+"  ["+t.getWidth()+"x"+t.getHeight()+" needs "+Math.round(l.getLineWidth(0))+"x"+l.getHeight()+"]");
    }
    /** The build's greeting: "Hello", or LUMA_GREETING / .local/greeting.txt (see build.sh). */
    private String welcome(){return L.t(getString(R.string.greeting));}
    private String today(){
        Locale l=Lang.locale();String d=new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(l,"EEEEMMMMd"),l).format(new Date());
        return d.isEmpty()?d:d.substring(0,1).toUpperCase(l)+d.substring(1);
    }
    private Tile nearestTile(float x){
        Tile best=null;float d=Float.MAX_VALUE;int[] l=new int[2];
        for(Tile t:tiles){if(t.index>=t.columns)break;t.getLocationOnScreen(l);float e=Math.abs(l[0]+t.getWidth()/2f-x);if(e<d){d=e;best=t;}}
        if(best!=null){lastDirectionY=1;lastDirectionX=0;}
        return best;
    }
    /** What the Home widgets need from the launcher: sizes, colours, sounds, the hero line and app details. */
    private final WidgetBoard.Host boardHost=new WidgetBoard.Host(){
        public float unit(){return unit;}
        public boolean light(){return light;}
        public boolean motion(){return MainActivity.this.motion();}
        public void step(int index){navigationSound(index);}
        public void open(){sound();}
        public void hero(String key,String title,String detail){holdGreeting=false;homeGreeting=false;setHero(key,title,detail);}
        public View up(){return tabs.get(0);}
        public View down(float x){return nearestTile(x);}
        public void pageChanged(){if(board!=null)homePage=board.index;}
        public App app(String pkg){return appIndex.get(pkg);}
        public void camera(House.Thing camera){cameraScreen(camera);}
        public View art(String pkg){App a=appIndex.get(pkg);return a==null?null:new Art(a);}
        public void launch(String pkg){App a=appIndex.get(pkg);if(a!=null)MainActivity.this.launch(a);else Lang.toast(MainActivity.this,"This app is not installed.");}
        public void start(Intent intent){try{startActivity(intent);overridePendingTransition(0,0);}catch(RuntimeException e){Lang.toast(MainActivity.this,"This can't be opened on this TV.");}}
        public SharedPreferences prefs(){return prefs;}
        public Activity activity(){return MainActivity.this;}
    };
    /** Apps opened from Luma, newest first: Up Next falls back to them without usage access. */
    private void remember(String pkg){
        ArrayList<String> list=new ArrayList<>();list.add(pkg+":"+System.currentTimeMillis());
        for(String e:prefs.getString("recent","").split(","))if(!e.isEmpty()&&!e.startsWith(pkg+":")&&list.size()<12)list.add(e);
        prefs.edit().putString("recent",String.join(",",list)).apply();
    }
    private void showGreeting() {
        homeGreeting=true;
        if(heroTitle==null || !page.equals("home"))return;
        setHero("@greeting",welcome(),today());
    }
    /** Cross-fades the hero to a new title and line. */
    private void setHero(String key,String title,String detail){
        if(heroTitle==null||key.equals(heroKey))return;heroKey=key;
        final TextView t=heroTitle,d=heroDescription;t.animate().cancel();d.animate().cancel();
        if(!motion()){t.setText(title);d.setText(detail);t.setAlpha(1);d.setAlpha(1);t.setTranslationY(0);d.setTranslationY(0);return;}
        t.animate().alpha(0).translationY(-px(4)).setDuration(90).withEndAction(()->{
            if(heroTitle!=t||!heroKey.equals(key))return;
            t.setText(title);d.setText(detail);t.setTranslationY(px(8));d.setTranslationY(px(5));d.setAlpha(0);
            t.animate().alpha(1).translationY(0).setDuration(300).setInterpolator(ease).start();
            d.animate().alpha(1).translationY(0).setDuration(360).setStartDelay(30).setInterpolator(ease).start();
        }).start();
        d.animate().alpha(0).setDuration(90).start();
    }
    private void selectApp(App app) {
        selectedPackage=app.pkg;
        if(holdGreeting){holdGreeting=false;return;}
        if(heroTitle==null || !page.equals("home") || !moving.isEmpty()) return;
        homeGreeting=false;setHero(app.pkg,app.label,app.description);
    }

    private void launch(App app) {
        try {
            Intent intent=getPackageManager().getLeanbackLaunchIntentForPackage(app.pkg);
            if (intent==null) intent=getPackageManager().getLaunchIntentForPackage(app.pkg);
            if (intent==null) throw new ActivityNotFoundException();
            sound(); startActivity(intent);overridePendingTransition(0,0);remember(app.pkg);
        } catch (RuntimeException error) { Lang.toast(this,"Could not open this app. It may be updating."); discover(); }
    }

    /* ---------- overlays: menus and notices (no stock dialogs) ---------- */
    private View nav(){return tabBar;}
    private int focusedTab(){for(int i=0;i<tabs.size();i++)if(tabs.get(i).hasFocus())return i;return -1;}
    private int pageTab(){return page.equals("apps")?1:page.equals("settings")?2:0;}
    /** Home's round buttons between Apps and Settings, in order. */
    private ArrayList<View> pills(){ArrayList<View> out=new ArrayList<>();for(View v:new View[]{updatePill,filmPill})if(v!=null&&v.isAttachedToWindow())out.add(v);return out;}
    /** What Left (-1) or Right (1) reaches from a page of the bar, or null at its ends. */
    private View besideTab(int index,int side){
        ArrayList<View> pills=pills();if(!pills.isEmpty()&&(index==1&&side>0||index==2&&side<0))return pills.get(side>0?0:pills.size()-1);
        for(int i=index+side;i>=0&&i<tabs.size();i+=side)if(tabs.get(i).getVisibility()==View.VISIBLE)return tabs.get(i);
        return null;
    }
    /** Slides the capsule under the focused page (solid), or the current one (a faint tint) when focus is elsewhere; none on a round
     *  button of the bar, which has a ring of its own. */
    private void moveTabIndicator(boolean animate){
        if(tabBar==null)return;
        int focused=focusedTab(),lit=focused>=0?focused:pageTab();boolean round=false;for(View pill:pills())round|=pill.hasFocus();
        int[] colors=new int[tabs.size()];
        for(int i=0;i<colors.length;i++)colors[i]=i==focused?Theme.onFocus(light):ink(i==lit?0xFF:0xB8);
        tabBar.show(round?-1:lit,focused>=0,focused>=0?Theme.focus(light):Theme.alpha(ink(0xFF),round?0:0x24),colors,animate);
    }
    private FrameLayout overlay;private View overlayReturn;private Runnable overlayCancel;
    private void closeOverlay(boolean cancelled){
        if(overlay==null)return;final FrameLayout o=overlay;overlay=null;Runnable c=overlayCancel;overlayCancel=null;if(cancelled&&c!=null)c.run();
        trapFocus(false);
        // A fade's end action is skipped when the animation is cancelled, which left the picker stuck over Home:
        // the closing overlay takes no focus, and is removed on a timer, not by the animation.
        o.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);o.animate().cancel();
        if(motion()){o.animate().alpha(0).setDuration(180).start();root.postDelayed(()->root.removeView(o),200);}else root.removeView(o);
        if(overlayReturn!=null){View r=overlayReturn;overlayReturn=null;root.post(r::requestFocus);}
        if(!page.equals("settings"))renderAppShelf(false);
    }
    private void trapFocus(boolean on){int mode=on?ViewGroup.FOCUS_BLOCK_DESCENDANTS:ViewGroup.FOCUS_BEFORE_DESCENDANTS;content.setDescendantFocusability(mode);((ViewGroup)nav()).setDescendantFocusability(mode);}
    private FrameLayout openOverlay(int scrim){
        // One overlay replacing another (About → Support) keeps the original place to return to.
        View back=overlay!=null?overlayReturn:getCurrentFocus();overlayReturn=null;closeOverlay(false);overlayReturn=back;
        trapFocus(true); // the page and tabs behind a dialog take no focus while it is open
        overlay=new FrameLayout(this);overlay.setBackgroundColor(scrim);overlay.setClipChildren(false);overlay.setTranslationZ(px(120));
        root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        if(motion()){overlay.setAlpha(0);overlay.animate().alpha(1).setDuration(220).setInterpolator(ease).start();}
        return overlay;
    }
    private TextView menuRow(LinearLayout list,CharSequence label,boolean checked,Runnable action){
        final CharSequence shown=L.t((CharSequence)label);
        TextView row=text("",15,Color.WHITE,"sans-serif-medium");row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(px(18),0,px(18),0);
        if(!L.rtl())row.setTextDirection(View.TEXT_DIRECTION_LTR);   // "العربية" in the language menu lines up with the other names
        row.setSingleLine(true);row.setEllipsize(android.text.TextUtils.TruncateAt.END);row.setFocusable(true);row.setFocusableInTouchMode(true);row.setSoundEffectsEnabled(false);
        if(checked)row.setCompoundDrawablePadding(px(8));
        Runnable paint=()->{boolean f=row.hasFocus();row.setBackground(f?shape(Theme.dark().focusFill,16):null);row.setTextColor(f?Theme.dark().onFocus:Color.WHITE);row.setText(checked?L.v("✓  "+shown):shown);};
        paint.run();
        row.setOnFocusChangeListener((v,f)->{paint.run();row.animate().cancel();if(motion())row.animate().scaleX(f?1.02f:1).scaleY(f?1.02f:1).setDuration(240).setInterpolator(ease).start();if(f)navigationSound(list.indexOfChild(row));});
        row.setOnClickListener(v->{sound();action.run();});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(42));lp.bottomMargin=px(4);list.addView(row,lp);return row;
    }
    /** A centred glass menu. pick receives the chosen index. */
    private void menu(String title,CharSequence[] items,int checked,java.util.function.IntConsumer pick){menu(title,items,checked,pick,null);}
    /** dress adds to a row, by its index, or is null. */
    private void menu(String title,CharSequence[] items,int checked,java.util.function.IntConsumer pick,java.util.function.ObjIntConsumer<TextView> dress){
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        int rows=Math.min(items.length,7);float h=74+rows*46+18;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(400),px(h));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        TextView t=text(title,20,Color.WHITE,"sans-serif-medium");t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);panel.addView(t,pos(352,28,24,24));
        ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);sv.setClipToPadding(false);sv.setPadding(px(10),0,px(10),0);
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(px(4),px(4),px(4),px(10));list.setClipToPadding(false);list.setClipChildren(false);sv.addView(list);
        panel.addView(sv,pos(400,h-66,0,62));
        View first=null;
        for(int i=0;i<items.length;i++){final int index=i;TextView r=menuRow(list,items[i],i==checked,()->{closeOverlay(false);pick.accept(index);});if(dress!=null)dress.accept(r,i);if(i==Math.max(0,checked)||first==null&&i==0)first=r;}
        if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
        final View focus=first;root.post(()->{if(focus!=null)focus.requestFocus();});
    }
    private void notice(String title,String message){
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(440),px(260));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        panel.addView(text(title,22,Color.WHITE,"sans-serif-medium"),pos(392,30,24,26));
        TextView body=text(message,14,0xC7FFFFFF,"sans-serif");body.setLineSpacing(px(5),1);panel.addView(body,pos(392,140,24,66));
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);panel.addView(list,pos(140,42,286,200));
        View done=menuRow(list,"Done",false,()->closeOverlay(false));((TextView)done).setGravity(Gravity.CENTER);root.post(done::requestFocus);
    }
    /** Non-comment lines of a res/raw text file, split on "|". */
    private ArrayList<String[]> rawLines(int id){
        ArrayList<String[]> out=new ArrayList<>();
        try(java.io.BufferedReader r=new java.io.BufferedReader(new java.io.InputStreamReader(getResources().openRawResource(id),java.nio.charset.StandardCharsets.UTF_8))){
            String line;while((line=r.readLine())!=null){line=line.trim();if(!line.isEmpty()&&!line.startsWith("#"))out.add(line.split("\\s*\\|\\s*",-1));}
        }catch(java.io.IOException ignored){}
        return out;
    }
    private String about(String key){for(String[] l:rawLines(R.raw.about))if(l[0].startsWith(key+"="))return l[0].substring(key.length()+1);return "";}
    private String version(){try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(PackageManager.NameNotFoundException e){return "";}}
    private ImageView qr(String name){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.FIT_CENTER);img.setBackground(shape(Color.WHITE,12));img.setPadding(px(5),px(5),px(5),px(5));
        int id=getResources().getIdentifier(name,"drawable",getPackageName());if(id!=0)img.setImageResource(id);return img;}
    /** Credits, links and a QR code to the source. */
    private void aboutScreen(){
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(600),px(330));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        panel.addView(text("Luma TV",26,Color.WHITE,"sans-serif-medium"),pos(380,34,26,24));
        panel.addView(text(L.f("Version {0}",version()),13,0x99FFFFFF,"sans-serif"),pos(380,18,27,62));
        TextView body=text("A calm home screen for Android TV. No ads, no sponsored rows, no tracking: your settings stay on this TV. Hold OK on an app to organise your Home.",13,0xC7FFFFFF,"sans-serif");body.setLineSpacing(px(4),1);panel.addView(body,pos(380,66,27,94));
        panel.addView(text(L.f("Made by {0}",about("author")),15,Color.WHITE,"sans-serif-medium"),pos(380,22,27,172));
        String links=about("github").replaceFirst("^https?://","")+"\n"+L.f("Based on {0}",about("based"));
        TextView link=text(links,12,0xB3FFFFFF,"sans-serif");link.setLineSpacing(px(4),1);panel.addView(link,pos(380,40,27,198));
        panel.addView(qr("qr_source"),pos(150,150,426,28));
        TextView caption=text("Source code",12,0x99FFFFFF,"sans-serif");caption.setGravity(Gravity.CENTER);panel.addView(caption,pos(150,18,426,184));
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.HORIZONTAL);panel.addView(list,pos(400,42,26,262));
        LinearLayout a=new LinearLayout(this),b=new LinearLayout(this);a.setOrientation(LinearLayout.VERTICAL);b.setOrientation(LinearLayout.VERTICAL);
        list.addView(a,new LinearLayout.LayoutParams(px(200),-1));LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(px(110),-1);gap.setMarginStart(px(10));list.addView(b,gap);
        View done=menuRow(b,"Done",false,()->closeOverlay(false));((TextView)done).setGravity(Gravity.CENTER);
        root.post(done::requestFocus);
    }
    /** Settings → Report a problem: a code that opens Luma's problem report on a phone (Reports). The TV serves it
     *  only while this screen is open. */
    private void reportScreen(){
        final Reports reports=Reports.get(this);
        String url=reports.start();
        if(url==null){notice("Report a problem","Connect the TV to Wi-Fi or a network cable first: the report opens on a phone on the same network.");return;}
        FrameLayout o=openOverlay(0xF20B0B0D);
        overlayCancel=reports::stop;
        TextView title=text("Report a problem",30,Color.WHITE,"sans-serif-medium");title.setLetterSpacing(-.02f);o.addView(title,pos(520,40,48,92));
        TextView body=text("Scan the code with your phone. Luma's report opens there: say what happened, then download it, copy it or report it on GitHub.",15,0xD9FFFFFF,"sans-serif");
        body.setLineSpacing(px(5),1);o.addView(body,pos(500,96,48,146));
        TextView privacy=text("The report has no names, addresses or passwords. It stays on the TV until you send it, and the code works only while this screen is open.",12.5f,0x99FFFFFF,"sans-serif");
        privacy.setLineSpacing(px(4),1);o.addView(privacy,pos(500,60,48,210));
        int crashes=Diag.recentCrashes();
        if(crashes>0){TextView c=text(L.p(crashes,"Luma crashed once this week.","Luma crashed {0} times this week."),12.5f,0xFFF2A27E,"sans-serif-medium");o.addView(c,pos(500,22,48,280));}
        FrameLayout plate=new FrameLayout(this);plate.setBackground(shape(Color.WHITE,22));o.addView(plate,pos(236,236,652,104));
        ImageView code=new ImageView(this);code.setImageBitmap(Qr.art(url,px(208)));plate.addView(code,pos(208,208,14,14));
        TextView address=text(url.replaceFirst("^http://",""),10.5f,0x99FFFFFF,"monospace");address.setGravity(Gravity.CENTER);address.setSingleLine(true);address.setTextDirection(View.TEXT_DIRECTION_LTR);o.addView(address,pos(300,18,620,352));
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);o.addView(list,pos(140,42,48,420));
        View done=menuRow(list,"Done",false,()->{reports.stop();closeOverlay(false);});((TextView)done).setGravity(Gravity.CENTER);root.post(done::requestFocus);
    }
    // Stock launchers that luma.sh may have switched off to let Luma be the home screen.
    static final String[] STOCK_HOMES={"com.google.android.tvlauncher","com.google.android.apps.tv.launcherx","com.google.android.leanbacklauncher"};
    private Intent homeIntent(){return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);}
    private boolean lumaIsHome(){ResolveInfo r=getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);return r!=null&&r.activityInfo!=null&&getPackageName().equals(r.activityInfo.packageName);}
    private void homeScreen(){
        if(!lumaIsHome()){becomeHome();return;}
        menu("Home screen",new String[]{"Keep Luma","Return to the TV's home screen"},0,choice->{if(choice==1)restoreHome();});
    }
    /* Android's own question makes Luma the home screen: asked once, the first time Luma opens, and again from Settings. */
    private static final String HOME_ASKED="home_asked";private static final int HOME_ROLE=71;
    private long homeAskedAt;private boolean homeFromSettings;
    private final Runnable homeQuestion=()->{
        if(!started||overlay!=null||saver!=null||Promo.on||!page.equals("home")||!hasWindowFocus()||prefs.getBoolean(HOME_ASKED,false)||lumaIsHome())return;
        prefs.edit().putBoolean(HOME_ASKED,true).apply();
        if(homeRole()!=null)askHomeRole(false);
        else if(homeSettings()!=null)menu("Make Luma your home screen?",new String[]{"Yes","Not now"},0,choice->{if(choice==0)becomeHome();});
    };
    /** Android 10 and newer; null where the TV has no such question. */
    private Intent homeRole(){
        if(Build.VERSION.SDK_INT<29)return null;
        android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);
        return roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)?roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME):null;
    }
    private Intent homeSettings(){Intent i=new Intent(Settings.ACTION_HOME_SETTINGS);return i.resolveActivity(getPackageManager())==null?null:i;}
    private void becomeHome(){if(homeRole()!=null)askHomeRole(true);else openHomeSettings();}
    private void askHomeRole(boolean fromSettings){
        homeFromSettings=fromSettings;homeAskedAt=SystemClock.elapsedRealtime();
        try{startActivityForResult(homeRole(),HOME_ROLE);}catch(RuntimeException e){Diag.warn("Home","role question: "+e.getClass().getSimpleName());if(fromSettings)openHomeSettings();}
    }
    private void openHomeSettings(){
        Intent i=homeSettings();if(i!=null)try{startActivity(i);return;}catch(RuntimeException ignored){/* a TV that lists it and won't open it */}
        homeByComputer();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=HOME_ROLE)return;
        if(result==RESULT_OK){if(!lumaIsHome())homeByComputer();} // granted, but this TV still puts its own launcher first
        // Android answers no by itself, showing nothing, once it was told not to ask again.
        else if(homeFromSettings&&SystemClock.elapsedRealtime()-homeAskedAt<600)openHomeSettings();
    }
    private void homeByComputer(){
        notice("Home screen","To make Luma your home screen, run  ./luma.sh home  on a computer with this TV on the same Wi-Fi. Some TVs also offer it in Settings → Apps → Default apps.");
    }
    /** Hands Home back to the TV's own launcher. A launcher switched off over ADB can only be switched on over ADB. */
    private void restoreHome(){
        PackageManager pm=getPackageManager();boolean off=false;
        for(String pkg:STOCK_HOMES)try{int state=pm.getApplicationEnabledSetting(pkg);off|=state==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER||state==PackageManager.COMPONENT_ENABLED_STATE_DISABLED;}catch(IllegalArgumentException notInstalled){}
        ResolveInfo other=null;
        for(ResolveInfo r:pm.queryIntentActivities(homeIntent(),0)){String pkg=r.activityInfo.packageName;if(pkg.equals(getPackageName())||pkg.equals("com.android.tv.settings")||pkg.contains("setupwraith")||pkg.contains("provision"))continue;if(other==null||r.priority>other.priority)other=r;}
        if(off||other==null){notice("Return to the TV's home screen","Your TV's own home screen was switched off from a computer so that Luma could replace it. Only a computer can switch it back on: run  ./luma.sh restore  in the Luma folder, with this TV on the same Wi-Fi.");return;}
        pm.clearPackagePreferredActivities(getPackageName());
        startActivity(homeIntent().setComponent(new ComponentName(other.activityInfo.packageName,other.activityInfo.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void appMenu(App app) {
        Set<String> hidden=new HashSet<>(prefs.getStringSet("hidden",Collections.emptySet()));
        String[] choices={"Open","Move","Move to first position",hidden.contains(app.pkg)?"Show on Home":"Hide from Home","App info"};
        menu(app.label,choices,-1,index-> {
            if (index==0) { launch(app); return; }
            if (index==1) { pickUp(app); return; }
            if (index==4) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+app.pkg))); return; }
            if (index==2) {
                ArrayList<String> ids=shownOrder();ids.remove(app.pkg);ids.add(0,app.pkg);hidden.remove(app.pkg);keepOrder(ids);
            } else if (!hidden.remove(app.pkg)) hidden.add(app.pkg);
            prefs.edit().putStringSet("hidden",hidden).apply();
            saveHomeArt();
            selectedPackage=app.pkg;showPage(page,true);
        });
    }

    /* ---------- moving apps with the arrows ---------- */
    /** The order while an app is being moved: saved, and sent to the other TVs, only when it is put down. */
    private ArrayList<String> arranged;
    /** The app held, or "". */
    private String moving="";
    /** Settings → Rearrange apps: on the Apps page OK picks apps up instead of opening them, until Back. */
    private boolean arranging;private int arrangeRow,hintNumber;
    /** The saved order, with Home's apps as Home shows them now: Most used starts from there. */
    private ArrayList<String> shownOrder(){
        ArrayList<String> ids=order();if(!mostUsed()||usage==null)return ids;
        ArrayList<String> shown=new ArrayList<>();for(App a:visibleApps(false))shown.add(a.pkg);
        Set<String> members=new HashSet<>(shown);int next=0;
        for(int i=0;i<ids.size();i++)if(members.contains(ids.get(i)))ids.set(i,shown.get(next++));
        return ids;
    }
    private void keepOrder(ArrayList<String> ids){
        arranged=null;boolean automatic=mostUsed();
        prefs.edit().putString("order",String.join(",",ids)).putInt(APP_ORDER,0).apply();usage=null;
        if(automatic)Lang.toast(this,"Home now keeps your order.");
    }
    private void arrangeApps(){showPage("apps",true);arranging=true;moveHint(null);}
    private void pickUp(App app){
        arranged=shownOrder();moving=app.pkg;selectedPackage=app.pkg;renderAppShelf(false);
        root.post(()->{Tile t=focusTarget();if(t==null)return;if(t.hasFocus())t.held();else t.requestFocus();moveHint(app);});
    }
    private void putDown(boolean keep){
        ArrayList<String> ids=arranged;moving="";
        if(keep&&ids!=null)keepOrder(ids);else arranged=null;
        sound();saveHomeArt();renderAppShelf(false);
        root.post(()->{
            Tile t=focusTarget();if(t==null)return;if(!t.hasFocus())t.requestFocus();t.held();
            if(arranging)moveHint(null);else if(page.equals("home"))setHero(t.app.pkg,t.app.label,t.app.description);
            else setHero("@apps","All your apps","Everything installed on this TV.");
        });
    }
    private void moveHint(App app){
        if(app!=null)setHero("@move"+(hintNumber++),app.label,"The arrows move it. OK puts it down, Back cancels.");
        else setHero("@move"+(hintNumber++),"Rearrange apps","OK picks an app up. Back when you're done.");
    }
    /** The held app changes places with another: the tiles stay, what they show is exchanged, and both glide over. */
    private void swapApps(Tile from,Tile to){
        int a=arranged.indexOf(from.app.pkg),b=arranged.indexOf(to.app.pkg);if(a<0||b<0)return;
        Collections.swap(arranged,a,b);
        App app=from.app;Art art=from.art;from.art.animate().cancel();to.art.animate().cancel();
        from.face.removeView(from.art);to.face.removeView(to.art);
        from.show(to.app,to.art);to.show(app,art);
        int[] p=new int[2],q=new int[2];from.getLocationInWindow(p);to.getLocationInWindow(q);
        for(Tile t:new Tile[]{from,to}){
            int way=t==to?1:-1;t.animate().cancel();
            if(!motion()){t.setTranslationX(0);t.setTranslationY(0);continue;}
            t.setTranslationX((p[0]-q[0])*way);t.setTranslationY((p[1]-q[1])*way);
            t.animate().translationX(0).translationY(0).setDuration(240).setInterpolator(ease).start();
        }
        to.requestFocus();
    }

    /* ---------- Updates (Updater) ---------- */
    private Updater updater;
    private View updatePill,filmPill,updateOption;private String updatePillKey;
    private Runnable updateDialogRefresh;
    private final Runnable updateListener=this::updateChanged;
    private void updateChanged(){
        if(isDestroyed())return;
        if(page.equals("home"))syncUpdatePill();
        if(page.equals("settings")){
            refreshOption(updateOption);
        }
        if(updateDialogRefresh!=null)updateDialogRefresh.run();
        if("@unknown-sources".equals(updater.problem())){updater.clearProblem();allowInstalls();}
    }
    private void refreshOption(View option){if(option instanceof SettingRow&&option.isAttachedToWindow())((SettingRow)option).refresh();}
    private static final android.view.animation.PathInterpolator PILL_EASE=new android.view.animation.PathInterpolator(.2f,0,0,1);
    /** Keeps the buttons just before Settings, which opens and closes. */
    private void placePill(){
        int away=tabBar.settingsReach()+px(Theme.now.glass?10+NavBar.PAD:10);
        if(filmPill!=null){filmPill.setTranslationX(L.rtl()?away:-away);away+=px(33+10);}
        if(updatePill!=null)updatePill.setTranslationX(L.rtl()?away:-away);
    }
    /** Focus and keys, the same for all of these buttons. */
    private void pillKeys(View pill,float grown){
        pill.setFocusable(true);pill.setFocusableInTouchMode(true);pill.setSoundEffectsEnabled(false);pill.setDefaultFocusHighlightEnabled(false);
        pill.setForeground(Theme.ring(false,unit));
        pill.setOnFocusChangeListener((v,f)->{
            pill.setForeground(Theme.ring(f,unit));pill.animate().cancel();pill.setAlpha(1);float scale=f?grown:1;
            if(motion())pill.animate().scaleX(scale).scaleY(scale).setDuration(150).setInterpolator(PILL_EASE).start();
            else{pill.setScaleX(scale);pill.setScaleY(scale);} // TiVì's grow at once where animations are off
            if(f)navigationSound(0);
            pill.post(()->moveTabIndicator(true));
            if(pill==filmPill){if(f)filmSays(House.get(this).filmName());else if(heroKey.startsWith("@film"))showGreeting();}
        });
        pill.setOnKeyListener((v,code,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
            int key=L.mirror(code),side=key==KeyEvent.KEYCODE_DPAD_RIGHT?1:key==KeyEvent.KEYCODE_DPAD_LEFT?-1:0;
            if(side!=0){ArrayList<View> pills=pills();int to=pills.indexOf(pill)+side;(to<0?tabs.get(1):to>=pills.size()?tabs.get(2):pills.get(to)).requestFocus();return true;}
            if(code==KeyEvent.KEYCODE_DPAD_DOWN){if(board!=null&&board.first()!=null)board.first().requestFocus();else focusFirst();return true;}
            return code==KeyEvent.KEYCODE_DPAD_UP;
        });
    }
    /** Home's top bar: starts the scene this TV keeps for films, chosen in Settings → Home → Home Assistant. */
    private void syncFilmPill(){
        House house=House.get(this);if(!House.ready||house.film().isEmpty()||Promo.on)return;
        ImageView pill=new ImageView(this);pill.setImageResource(R.drawable.nav_film);pill.setColorFilter(ink(0xFF));pill.setPadding(px(8),px(8),px(8),px(8));
        pill.setBackground(shape(Theme.alpha(ink(0xFF),0x24),16.5f));pill.setContentDescription(L.t("Cinema scene"));pillKeys(pill,1.15f);
        pill.setOnClickListener(v->{
            sound();filmSays(L.t("One moment…"));
            house.run(house.film(),done->{
                if(isDestroyed())return;
                if(pill.hasFocus())filmSays(L.t(done?"Started":"Home Assistant doesn't answer."));
                else if(!done)Lang.toast(this,"Home Assistant doesn't answer.");
            });
        });
        FrameLayout.LayoutParams place=pos(33,33,0,19.5f);place.gravity=Gravity.TOP|Gravity.END;place.setMarginEnd(px(48));
        content.addView(pill,place);filmPill=pill;placePill();
    }
    private void filmSays(String detail){homeGreeting=false;setHero("@film"+detail,L.t("Cinema scene"),detail);}
    /** Home's top bar: a round button with an arrow while an update waits (Update available), and for a few days after one
     *  installed (What's new). */
    private void syncUpdatePill(){
        Updater.Release r=updater.update();String from=updater.whatsNewFrom();
        String label=null;boolean fresh=false;
        if(r!=null&&!updater.postponed()&&updater.mode()!=Updater.OFF)label=updater.phase()==Updater.Phase.INSTALLING?L.t("Updating…"):L.t("Update available");
        else if(from!=null){label=L.t("What's new");fresh=true;}
        String key=label==null?null:label+light+Theme.now.id;
        if(key!=null&&key.equals(updatePillKey)&&updatePill!=null&&updatePill.getParent()==content)return;
        if(updatePill!=null){content.removeView(updatePill);updatePill=null;}
        updatePillKey=key;if(label==null||Promo.on)return;
        // The same two as TiVì's (UpdateBadge and WhatsNewPill in its TopNav.kt): the colours stay, focus adds a ring.
        boolean whatsNew=fresh;
        LinearLayout pill=new LinearLayout(this);pill.setGravity(Gravity.CENTER);pill.setBackground(shape(Theme.now.bright,16.5f));
        pill.setContentDescription(label);
        ImageView icon=new ImageView(this);icon.setImageResource(whatsNew?R.drawable.nav_whats_new:R.drawable.nav_update);icon.setColorFilter(Theme.now.onBright);
        int size=px(whatsNew?17:20);LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(size,size);pill.addView(icon,il);
        if(whatsNew){
            pill.setPadding(px(13),0,px(13),0);il.setMarginEnd(px(7));
            TextView t=text(L.v(label),15,Theme.now.onBright,"sans-serif-medium");t.setSingleLine(true);pill.addView(t,new LinearLayout.LayoutParams(-2,-2));
        }
        pillKeys(pill,whatsNew?1.08f:1.15f);
        pill.setOnClickListener(v->{sound();if(whatsNew)whatsNewDialog();else{Updater.Release u=updater.update();if(u!=null)updateDialog(u);}});
        FrameLayout.LayoutParams place=pos(whatsNew?-2:33,33,0,19.5f);place.gravity=Gravity.TOP|Gravity.END;place.setMarginEnd(px(48));
        content.addView(pill,place);updatePill=pill;placePill();
        if(motion()&&revealed){pill.setAlpha(0);pill.animate().alpha(1).setDuration(400).setInterpolator(ease).start();}
    }
    private String updateState(){
        switch(updater.phase()){
            case CHECKING:return "Checking…";
            case DOWNLOADING:return L.f("Downloading {0}%",updater.progress());
            case INSTALLING:return "Updating…";
            default:
                Updater.Release r=updater.update();
                if(r!=null)return L.f("Luma {0}",r.version);
                return updater.everChecked()?"Up to date":"";
        }
    }
    private void updatePreview(){
        Updater.Release r=updater.update();String problem=updater.problem();String body;
        if(problem!=null&&!problem.startsWith("@"))body=L.t(problem);
        else if(updater.phase()==Updater.Phase.CHECKING)body=L.t("Looking for a new version of Luma…");
        else if(r!=null)body=L.f(updater.phase()==Updater.Phase.READY?"Luma {0} is ready to install. Select to see what's new.":"Luma {0} is available. Select to see what's new.",r.version);
        else if(updater.everChecked())body=L.f("Luma {0} is the latest version. Checked {1}.",updater.version(),checkedWhen(updater.checkedAt()));
        else body=L.f("Luma {0}. Select to look for a new version.",updater.version());
        tell(body);
    }
    /** "today at 18:40", or the date. */
    private String checkedWhen(long at){
        Calendar then=Calendar.getInstance(),today=Calendar.getInstance();then.setTimeInMillis(at);
        String time=new SimpleDateFormat("HH:mm",Locale.getDefault()).format(new Date(at));
        if(then.get(Calendar.YEAR)==today.get(Calendar.YEAR)&&then.get(Calendar.DAY_OF_YEAR)==today.get(Calendar.DAY_OF_YEAR))return L.f("today at {0}",time);
        return java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG,Lang.locale()).format(new Date(at));
    }
    /** Android's standard installer needs "Install unknown apps" for Luma, once. */
    private void allowInstalls(){
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(460),px(238));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        TextView head=text("Allow Luma to install updates",22,Color.WHITE,"sans-serif-medium");head.setMaxLines(1); // longer in other languages: it shrinks to one line
        head.setAutoSizeTextTypeUniformWithConfiguration(px(14),px(22),1,android.util.TypedValue.COMPLEX_UNIT_PX);panel.addView(head,pos(412,30,24,26));
        TextView body=text("Android asks once. In Settings → Apps → Security & restrictions → Unknown sources, turn on Luma TV, then come back: the update continues by itself.",14,0xC7FFFFFF,"sans-serif");
        body.setSingleLine(false);body.setLineSpacing(px(5),1);panel.addView(body,pos(412,100,24,68));
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.HORIZONTAL);panel.addView(list,pos(412,42,24,174));
        LinearLayout a=new LinearLayout(this),b=new LinearLayout(this);a.setOrientation(LinearLayout.VERTICAL);b.setOrientation(LinearLayout.VERTICAL);
        list.addView(a,new LinearLayout.LayoutParams(px(250),-1));LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(px(150),-1);gap.setMarginStart(px(12));list.addView(b,gap);
        View go=menuRow(a,"Open Settings",false,()->{closeOverlay(false);openUnknownSources();});((TextView)go).setGravity(Gravity.CENTER);
        View later=menuRow(b,"Not now",false,()->{updater.stopWaiting();closeOverlay(false);});((TextView)later).setGravity(Gravity.CENTER);
        root.post(go::requestFocus);
    }
    private void openUnknownSources(){
        Intent[] tries={new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())),new Intent(Settings.ACTION_SECURITY_SETTINGS),new Intent(Settings.ACTION_SETTINGS)};
        for(Intent intent:tries){
            ResolveInfo r=getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
            if(r==null||r.activityInfo==null||r.activityInfo.packageName.contains("frameworkpackagestubs"))continue;
            try{startActivity(intent);return;}catch(RuntimeException ignored){}
        }
    }
    /** A dialog button whose label follows the update's progress. */
    private TextView liveButton(LinearLayout list,java.util.function.Supplier<CharSequence> label,Runnable action){
        TextView row=text("",15,Color.WHITE,"sans-serif-medium");row.setGravity(Gravity.CENTER);row.setPadding(px(14),0,px(14),0);
        row.setSingleLine(true);row.setEllipsize(android.text.TextUtils.TruncateAt.END);row.setFocusable(true);row.setFocusableInTouchMode(true);row.setSoundEffectsEnabled(false);
        Runnable paint=()->{boolean f=row.hasFocus();row.setBackground(f?shape(Theme.dark().focusFill,16):shape(0x14FFFFFF,16));row.setTextColor(f?Theme.dark().onFocus:Color.WHITE);row.setText(L.v(label.get().toString()));};
        paint.run();row.setTag(paint);
        row.setOnFocusChangeListener((v,f)->{paint.run();row.animate().cancel();if(motion())row.animate().scaleX(f?1.03f:1).scaleY(f?1.03f:1).setDuration(240).setInterpolator(ease).start();if(f)navigationSound(list.indexOfChild(row));});
        row.setOnClickListener(v->{sound();action.run();});
        list.addView(row,new LinearLayout.LayoutParams(-1,-1));return row;
    }
    /** Notes in a panel that Up and Down scroll while a button keeps the focus. */
    private ScrollView notesView(FrameLayout panel,String notes,float w,float h,float x,float y){
        ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);sv.setFocusable(false);sv.setVerticalFadingEdgeEnabled(true);sv.setFadingEdgeLength(px(24));sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView body=text("",13.5f,0xD9FFFFFF,"sans-serif");body.setLineSpacing(px(5),1);body.setTextDirection(View.TEXT_DIRECTION_LTR);body.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        // Bullets hang: a wrapped line starts under the text, not under the dot.
        android.text.SpannableStringBuilder b=new android.text.SpannableStringBuilder(notes);int indent=Math.round(body.getPaint().measureText("•  "));
        for(int at=0;at<notes.length();){int end=notes.indexOf('\n',at);if(end<0)end=notes.length();
            if(notes.startsWith("•  ",at))b.setSpan(new android.text.style.LeadingMarginSpan.Standard(0,indent),at,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);at=end+1;}
        body.setText(b);
        sv.addView(body,new ScrollView.LayoutParams(-1,-2));panel.addView(sv,pos(w,h,x,y));return sv;
    }
    private View.OnKeyListener scrolls(ScrollView sv){
        return (v,key,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN||(key!=KeyEvent.KEYCODE_DPAD_UP&&key!=KeyEvent.KEYCODE_DPAD_DOWN))return false;
            sv.smoothScrollBy(0,key==KeyEvent.KEYCODE_DPAD_DOWN?px(90):-px(90));return true;
        };
    }
    /** Luma X.Y: its date and size, what's new, and Update now / Later. Follows the download as it runs. */
    private void updateDialog(Updater.Release r){
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(560),px(380));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        panel.addView(text(L.f("Luma {0}",r.version),24,Color.WHITE,"sans-serif-medium"),pos(500,32,28,24));
        ArrayList<String> facts=new ArrayList<>();
        if(r.published>0)facts.add(java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG,Lang.locale()).format(new Date(r.published)));
        if(r.size>0)facts.add(L.f("{0} MB",String.format(Lang.locale(),"%.1f",r.size/1048576f)));
        facts.add(L.f("You have {0}",updater.version()));
        TextView sub=text(L.v(android.text.TextUtils.join("  ·  ",facts)),13,0x99FFFFFF,"sans-serif");sub.setSingleLine(true);panel.addView(sub,pos(500,18,29,62));
        String notes=Updater.notes(r.notes);
        ScrollView sv=notesView(panel,notes.isEmpty()?L.t("This version has no notes."):notes,504,204,28,94);
        TextView status=text("",12.5f,0x99FFFFFF,"sans-serif");status.setSingleLine(true);status.setEllipsize(android.text.TextUtils.TruncateAt.END);panel.addView(status,pos(504,18,28,306));
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);panel.addView(row,pos(504,42,28,326));
        LinearLayout a=new LinearLayout(this),b=new LinearLayout(this);
        row.addView(a,new LinearLayout.LayoutParams(px(300),-1));LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(px(190),-1);gap.setMarginStart(px(14));row.addView(b,gap);
        TextView go=liveButton(a,()->{switch(updater.phase()){
                case DOWNLOADING:return updater.installQueued()?L.f("Installs after download · {0}%",updater.progress()):L.f("Downloading {0}%",updater.progress());
                case INSTALLING:case CONFIRMING:return L.t("Updating…");
                case CHECKING:return L.t("Checking…");
                default:return L.t("Update now");}},
            ()->{Updater.Phase p=updater.phase();if(p==Updater.Phase.DOWNLOADING){updater.installWhenReady(r);return;}if(p==Updater.Phase.INSTALLING||p==Updater.Phase.CHECKING)return;updater.install(r,true);});
        TextView later=liveButton(b,()->L.t("Later"),()->{updater.later();updateDialogRefresh=null;closeOverlay(false);});
        go.setOnKeyListener(scrolls(sv));later.setOnKeyListener(scrolls(sv));
        updateDialogRefresh=()->{
            if(overlay!=o){updateDialogRefresh=null;return;}
            ((Runnable)go.getTag()).run();
            String p=updater.problem();
            status.setText(p!=null&&!p.startsWith("@")?L.t(p):updater.phase()==Updater.Phase.INSTALLING?L.t("Android may ask you to confirm."):"");
        };
        updateDialogRefresh.run();
        if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
        root.post(go::requestFocus);
    }
    /** After an update: what's new in the version now running. */
    private void whatsNewDialog(){
        updater.whatsNewSeen();
        Updater.Release r=updater.current();
        FrameLayout o=openOverlay(0xA6000000);
        FrameLayout panel=new FrameLayout(this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(560),px(360));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
        panel.addView(text(L.f("What's new in Luma {0}",updater.version()),24,Color.WHITE,"sans-serif-medium"),pos(500,32,28,24));
        String from=prefs.getString("update_from","");
        TextView sub=text(from.isEmpty()?"":L.f("Updated from {0}",from),13,0x99FFFFFF,"sans-serif");sub.setSingleLine(true);panel.addView(sub,pos(500,18,29,62));
        String notes=r==null?"":Updater.notes(r.notes);
        ScrollView sv=notesView(panel,notes.isEmpty()?L.f("Luma {0} is installed and ready.",updater.version()):notes,504,206,28,94);
        LinearLayout row=new LinearLayout(this);panel.addView(row,pos(160,42,372,302));
        TextView done=liveButton(row,()->L.t("Done"),()->closeOverlay(false));done.setOnKeyListener(scrolls(sv));
        if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
        root.post(done::requestFocus);
        if(page.equals("home"))syncUpdatePill();
    }
    /* ---------- Settings ---------- */
    /** What a settings row says under its name: called by the row's own description, which works it out afresh. */
    private void tell(String body){if(telling!=null)telling.tell(body);}
    private SettingRow telling;
    /** The page as TiVì lays it out: the categories in a panel on the left, the rows of the highlighted one beside it. */
    private int settingsCategory;private FrameLayout settingsPanels;
    private final ArrayList<View> settingsCategories=new ArrayList<>();
    private LinearLayout panel(String title,int icon){
        final int index=settingsCategories.size();
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(px(22),px(27),px(22),px(48));list.setClipChildren(false);list.setClipToPadding(false);list.setTag(index);
        TextView head=text(title,28,ink(0xFF),"sans-serif-medium");LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.bottomMargin=px(16);list.addView(head,hp);
        list.setVisibility(View.GONE);settingsPanels.addView(list,new FrameLayout.LayoutParams(-1,-2));
        TextView entry=text(title,15,ink(0xFF),"sans-serif-medium");entry.setGravity(Gravity.CENTER_VERTICAL);entry.setSingleLine(true);entry.setEllipsize(android.text.TextUtils.TruncateAt.END);
        entry.setPaddingRelative(px(16),0,px(12),0);entry.setCompoundDrawablePadding(px(14));entry.setFocusable(true);entry.setFocusableInTouchMode(true);entry.setSoundEffectsEnabled(false);
        android.graphics.drawable.Drawable glyph=getDrawable(icon).mutate();glyph.setBounds(0,0,px(22),px(22));entry.setCompoundDrawablesRelative(glyph,null,null,null);
        entry.setOnFocusChangeListener((v,f)->{
            paintCategory(index);entry.animate().cancel();float s=f?1.03f:1;
            if(motion())entry.animate().scaleX(s).scaleY(s).setDuration(300).setInterpolator(spring).start();else{entry.setScaleX(s);entry.setScaleY(s);}
            // A moment's wait: holding the arrow runs down the list without laying out every page on the way.
            entry.removeCallbacks(showCategory);if(f){navigationSound(index);wantedCategory=index;entry.postDelayed(showCategory,70);}});
        entry.setOnClickListener(v->{sound();enterCategory(index);});
        entry.setOnKeyListener((v,code,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;int key=L.mirror(code);
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT){enterCategory(index);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN){int next=index+(key==KeyEvent.KEYCODE_DPAD_DOWN?1:-1);if(next>=0&&next<settingsCategories.size())settingsCategories.get(next).requestFocus();return true;}
            return key==KeyEvent.KEYCODE_DPAD_LEFT;});
        settingsCategories.add(entry);paintCategory(index);
        return list;
    }
    private int wantedCategory;private final Runnable showCategory=()->selectCategory(wantedCategory);
    private void paintCategory(int i){
        if(i>=settingsCategories.size())return;TextView v=(TextView)settingsCategories.get(i);boolean f=v.hasFocus();
        v.setBackground(shape(f?Theme.focus(light):i==settingsCategory?Theme.chosen(light):0,16));int c=f?Theme.onFocus(light):ink(0xFF);v.setTextColor(c);v.getCompoundDrawablesRelative()[0].setTint(c);
    }
    /** Shows a category's rows. Their descriptions and pictures are worked out only now. */
    private void selectCategory(int index){
        if(settingsPanels==null||!page.equals("settings")||index>=settingsPanels.getChildCount())return;
        ViewGroup list=(ViewGroup)settingsPanels.getChildAt(index);if(list.getVisibility()==View.VISIBLE)return;
        int before=settingsCategory;settingsCategory=index;settingsPanels.getChildAt(before).setVisibility(View.GONE);
        for(int i=0;i<list.getChildCount();i++)if(list.getChildAt(i) instanceof SettingRow)((SettingRow)list.getChildAt(i)).refresh();
        list.setVisibility(View.VISIBLE);if(settingsGlide!=null)settingsGlide.cancel();settingsScroll.scrollTo(0,0);settingsScroll.setTag(index);
        paintCategory(before);paintCategory(index);
    }
    private void enterCategory(int index){
        selectCategory(index);ViewGroup list=(ViewGroup)settingsPanels.getChildAt(index);
        for(int i=0;i<list.getChildCount();i++)if(list.getChildAt(i).isFocusable()){list.getChildAt(i).requestFocus();return;}
    }
    private void settings(boolean focus) {
        final int kept=settingsScroll!=null&&settingsScroll.getTag()==(Object)settingsCategory?settingsScroll.getScrollY():0;
        settingsCategories.clear();
        FrameLayout side=new FrameLayout(this);side.setTag("still");side.setBackgroundColor(Theme.now.glass?0:Theme.now.surface);content.addView(side,pos(340,540,0,0));
        // A slab clear of the screen's edges; what it holds stays where it is.
        if(Theme.now.glass){View slab=new View(this);slab.setBackground(Theme.slab(Theme.now.surfaceHigh,24,unit));side.addView(slab,pos(314,516,26,10));}
        side.addView(text("Settings",28,ink(0xFF),"sans-serif-medium"),pos(272,36,48,27));
        ScrollView menu=new ScrollView(this);menu.setVerticalScrollBarEnabled(false);menu.setOverScrollMode(View.OVER_SCROLL_NEVER);menu.setVerticalFadingEdgeEnabled(true);menu.setFadingEdgeLength(px(32));
        LinearLayout entries=new LinearLayout(this);entries.setOrientation(LinearLayout.VERTICAL);entries.setPaddingRelative(px(48),px(6),px(20),px(27));entries.setClipChildren(false);entries.setClipToPadding(false);
        menu.addView(entries);side.addView(menu,pos(340,465,0,75));
        // The list scrolls itself (reveal): the stock ScrollView stops a focused row flush with its edge.
        ScrollView sv=new ScrollView(this){@Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect){return 0;}};
        sv.setVerticalScrollBarEnabled(false); sv.setClipToPadding(false); sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true); sv.setFadingEdgeLength(px(40));sv.setFocusable(false);
        settingsPanels=new FrameLayout(this);settingsPanels.setClipChildren(false);sv.addView(settingsPanels);settingsScroll=sv;
        FrameLayout frame=new FrameLayout(this); frame.setTag("scroll-frame"); frame.addView(sv,new FrameLayout.LayoutParams(-1,-1)); content.addView(frame,pos(576,540,358,0));
        ArrayList<View> controls=new ArrayList<>();
        LinearLayout list=panel("Appearance",R.drawable.set_appearance);
        // The themes themselves, each with its picture, as in TiVì's Appearance page.
        TextView about=text("The colours of the whole launcher, the same as in TiVì.",14,Theme.now.text2,"sans-serif");
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=-px(6);ap.bottomMargin=px(16);list.addView(about,ap);
        if(suite.modes()){
            int row=controls.size(),mode=Arrays.asList(Theme.MODES).indexOf(Theme.mode(prefs));
            controls.add(option(list,"Light or dark",()->THEME_MODES[mode],null,()->menu("Light or dark",THEME_MODES,mode,choice->chooseTheme(Theme.now.id,Theme.MODES[choice],row)),
                ()->tell("For Violet, Slate blue and Brick. Automatic is light by day and dark from sunset.")));
        }
        boolean day=Theme.day(this,prefs);
        for(Theme one:Theme.ALL){
            if(!suite.knows(one))continue;Theme theme=one.version(day&&one.flat());
            int row=controls.size();SettingRow r=option(list,theme.name,theme==Theme.now?()->"✓":null,null,()->chooseTheme(theme.id,Theme.mode(prefs),row),()->{});
            r.picture(theme.picture(px(112),px(52)));controls.add(r);
        }
        controls.add(option(list,"Fluid motion",null,"motion",()->{},()->tell("Springy focus and gentle depth. Turn off for a calmer, simpler screen.")));
        list=panel("Home",R.drawable.nav_home);
        controls.add(option(list,"Clock",null,"clock",()->{},()->tell("Shows the time in the top-right corner of every page.")));
        int layoutRow=controls.size();
        controls.add(option(list,"Home layout",()->HOME_LAYOUTS[homeLayout()],null,()->chooseHomeLayout(layoutRow),
            ()->tell("Full Home shows your widgets above the apps. Apps only leaves the greeting and your apps.")));
        int sizeRow=controls.size();
        controls.add(option(list,"App size",()->APP_SIZES[appSize()],null,()->menu("App size",APP_SIZES,appSize(),choice->{
                prefs.edit().putInt(APP_SIZE,choice).apply();saveHomeArt();showPage("settings",false);controlsFocus(sizeRow);}),
            ()->tell("Smaller apps fit more in a row on Home: Large shows 6, Medium 8, Small 10.")));
        int rowsRow=controls.size();
        controls.add(option(list,"App rows",()->APP_ROW_CHOICES[allRows()?1:0],null,()->menu("App rows",APP_ROW_CHOICES,allRows()?1:0,choice->{
                prefs.edit().putInt(APP_ROWS,choice).apply();showPage("settings",false);controlsFocus(rowsRow);}),
            ()->tell(allRows()?"Home shows every app, in as many rows as it takes. Down moves to the next row.":"Home shows one row of your first apps. The Apps tab has all of them.")));
        int orderRow=controls.size();
        controls.add(option(list,"App order",()->APP_ORDERS[mostUsed()?1:0],null,()->menu("App order",APP_ORDERS,mostUsed()?1:0,choice->{
                prefs.edit().putInt(APP_ORDER,choice).apply();refreshUsage(false);
                if(choice==1&&!usageAllowed())try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(RuntimeException e){Lang.toast(this,"Allow usage access for Luma in the TV's settings.");}
                showPage("settings",false);controlsFocus(orderRow);}),
            ()->tell(!mostUsed()?"Home keeps the order you set: hold OK on an app to move it. Most used puts the apps you use most first."
                :usageAllowed()?"The apps you used most in the last four weeks come first. Apps you haven't used keep your order."
                :"Most used needs usage access, so Home keeps your order for now. Allow it for Luma in Settings → Apps → Special app access → Usage access.")));
        arrangeRow=controls.size();
        controls.add(option(list,"Rearrange apps",()->"",null,this::arrangeApps,()->tell("Opens your apps: OK picks one up, the arrows move it, OK puts it down. The first ones are the ones Home shows.")));
        widgetsRow=controls.size();
        controls.add(option(list,"Home widgets",this::widgetSummary,null,this::widgetEditor,
            ()->{ArrayList<String> kinds=new ArrayList<>();kinds.add("Up Next");kinds.add("Weather");if(House.ready)kinds.add("House");if(Suite.linked)kinds.add("TiVì channels");if(InputsWidget.count>0)kinds.add("Inputs");kinds.add("Now Playing");kinds.add("Control");
                tell(L.f("Choose what Home shows above your apps — {0} — and their order. Left and Right turn the pages.",L.list(kinds)));}));
        houseRow=controls.size();
        controls.add(option(list,"Home Assistant",()->{int n=House.items(prefs).size();return !House.ready?"Not linked":n==0?"Linked":L.p(n,"1 thing","{0} things");},null,()->{if(House.ready)houseMenu(0);else houseLink();},
            ()->tell(!House.ready?"Your lights, blinds, scenes, sensors and cameras on Home. Link it once by scanning a code with your phone."
                :L.f("Linked to {0}. Choose what Home shows and how many tiles fit on a page.",House.get(this).name()))));
        locationRow=controls.size();
        controls.add(option(list,"Weather location",()->{Places.Place p=Places.pinned(prefs);return p==null?"Automatic":p.name;},null,this::locationPicker,
            ()->tell(locationAbout())));
        controls.add(option(list,"Home screen",()->lumaIsHome()?"Luma":"TV default",null,this::homeScreen,
            ()->tell(lumaIsHome()?"Luma opens when you press Home. Choose to return to your TV's own home screen.":"Your TV's own home screen opens when you press Home. OK makes it Luma.")));
        list=panel("Screensaver",R.drawable.set_screensaver);
        int saverRow=controls.size();
        controls.add(option(list,"Screensaver",()->{int m=Saver.minutes(prefs);return m==0?"Never":L.p(m,"1 minute","{0} minutes");},null,()->{
                String[] names=new String[Saver.CHOICES.length];int now=0;for(int i=0;i<names.length;i++){int m=Saver.CHOICES[i];names[i]=m==0?"Never":L.p(m,"1 minute","{0} minutes");if(m==Saver.minutes(prefs))now=i;}
                menu("Screensaver",names,now,choice->{prefs.edit().putInt(Saver.MINUTES,Saver.CHOICES[choice]).apply();used();showPage("settings",false);controlsFocus(saverRow);});},
            ()->tell("On Home, after these minutes without the remote: the time, the weather and the latest films and series from TiVì.")));
        controls.add(option(list,"Whole TV",()->saverIsTv()?"On":"Off",null,this::tvSaver,
            ()->tell(saverIsTv()?"This is the TV's own screensaver, in every app.":"Choose Luma as the TV's screensaver to see it in every app. OK opens the TV's settings.")));
        controls.add(option(list,"Try the screensaver",()->"",null,this::showSaver,()->tell("Any key ends it.")));
        list=panel("Updates",R.drawable.set_updates);
        updateOption=option(list,"Check for updates",this::updateState,null,()->{Updater.Release r=updater.update();if(r!=null)updateDialog(r);else updater.check(true);},this::updatePreview);controls.add(updateOption);
        int modeRow=controls.size();
        controls.add(option(list,"Automatic updates",()->Updater.MODES[updater.mode()],null,()->menu("Automatic updates",Updater.MODES,updater.mode(),choice->{
                updater.setMode(choice);showPage("settings",false);controlsFocus(modeRow);}),
            ()->tell(new String[]{
                "New versions download in the background and install while the TV sleeps or an app is open. Home then shows what's new.",
                "New versions download in the background, and a small Update button appears on Home. One press installs.",
                "Luma doesn't look for new versions by itself. Check for updates still works."}[updater.mode()])));
        list=panel("System",R.drawable.set_system);
        uiLanguageRow=controls.size();
        controls.add(option(list,"Language",this::languageName,null,this::languageMenu,
            ()->{String tv=L.NAMES[Math.max(0,Arrays.asList(L.CODES).indexOf(Lang.system()))];
                tell(Lang.chosen(this).isEmpty()?L.f("Luma speaks the TV's language: {0}. Choose another one for Luma alone.",tv)
                    :L.f("Luma's language: {0}. The TV's language: {1}. Choose “Same as the TV” to follow the TV again.",L.NAMES[Arrays.asList(L.CODES).indexOf(L.code())],tv));}));
        controls.add(option(list,"Navigation sounds",null,"sound",()->{},()->tell("Soft, quiet feedback as you move and open apps.")));
        if(Suite.linked)controls.add(option(list,"Same on every TV",null,Suite.SHARE,()->suite.refresh(),
            ()->tell(suite.share?"These settings follow you to the other TVs at home, through the sharing set up in TiVì. Animations and language stay as they are on each TV."
                :"TiVì can keep these settings the same on every TV at home. It needs sharing: set it up in TiVì's settings, and it works here too.")));
        controls.add(option(list,"Device settings",()->"",null,()->startActivity(new Intent(Settings.ACTION_SETTINGS)),()->tell("Network, picture, sound and accounts.")));
        controls.add(option(list,"Report a problem",()->{int n=Diag.recentCrashes();return n==0?"":L.p(n,"1 crash","{0} crashes");},null,this::reportScreen,
            ()->tell("If something goes wrong, open Luma's report on your phone and send it to the developer. It holds no names, addresses or passwords.")));
        controls.add(option(list,"About Luma",()->"",null,this::aboutScreen,()->tell(L.f("Version {0} · made by {1}",version(),about("author")))));
        content.setTag(controls);
        for(View entry:settingsCategories){LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,px(52));ep.bottomMargin=px(6);entries.addView(entry,ep);}
        int shown=settingsCategory;selectCategory(shown);
        // Rebuilt after a choice, the list stays where it was.
        if(kept>0)sv.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){@Override public void onLayoutChange(View v,int l,int tp,int rt,int bt,int ol,int ot,int or,int ob){sv.removeOnLayoutChangeListener(this);sv.scrollTo(0,kept);}});
        if(focus)root.post(()->{if(shown<settingsCategories.size())settingsCategories.get(shown).requestFocus();});
    }
    private static final String[] THEME_MODES={"Automatic","Light@@theme","Dark@@theme"};
    private void chooseTheme(String id,String mode,int settingsRow){
        boolean turned=!mode.equals(Theme.mode(prefs)),other=!id.equals(Theme.now.id);
        // The answer TiVì gave was for the old mode.
        prefs.edit().putString(Theme.KEY,id).putString(Theme.MODE,mode).remove(Theme.TOLD_AT).apply();suite.look(other?id:null,turned?mode:null);syncLook();wallpaper.draw();showPage("settings",false);controlsFocus(settingsRow);
    }
    private ScrollView settingsScroll;private ValueAnimator settingsGlide;private int widgetsRow,locationRow,houseRow;
    /** Scrolls the settings list so the focused row, with room for its lift and shadow (and its group's caption
     *  above the first row of a group), clears the faded edges. */
    private void reveal(View row){
        ScrollView sv=settingsScroll;if(sv==null||!(row.getParent() instanceof ViewGroup)||row.getParent().getParent()!=settingsPanels)return;
        // Just built or just shown: its place is known once it is laid out.
        boolean fresh=row.isLayoutRequested()||row.getHeight()==0;
        if(fresh)sv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){sv.getViewTreeObserver().removeOnPreDrawListener(this);if(row.hasFocus()&&row.getHeight()>0)scrollTo(sv,row,false);return true;}});
        else scrollTo(sv,row,motion());
    }
    private void scrollTo(ScrollView sv,View row,boolean glide){
        ViewGroup list=(ViewGroup)row.getParent();if(list==null)return;int i=list.indexOfChild(row),top=row.getTop(),bottom=row.getBottom();
        if(i>0&&!list.getChildAt(i-1).isFocusable()&&list.getChildAt(i-1).getVisibility()==View.VISIBLE)top=list.getChildAt(i-1).getTop();
        boolean first=true;for(int n=0;n<i;n++)first&=!list.getChildAt(n).isFocusable();
        if(first)top=0;
        int margin=px(54),h=sv.getHeight(),y=sv.getScrollY(),max=Math.max(0,list.getHeight()-h),target=y;
        if(top-margin<y)target=top-margin;else if(bottom+margin>y+h)target=bottom+margin-h;
        target=Math.max(0,Math.min(max,target));
        if(settingsGlide!=null)settingsGlide.cancel();
        if(target==y)return;
        if(!glide){sv.scrollTo(0,target);return;}
        settingsGlide=ValueAnimator.ofInt(y,target);settingsGlide.setDuration(420);settingsGlide.setInterpolator(ease);
        settingsGlide.addUpdateListener(a->sv.scrollTo(0,(int)a.getAnimatedValue()));settingsGlide.start();
    }
    private String widgetSummary(){boolean inputs=InputsWidget.available(this,prefs);int n=0;for(String id:WidgetBoard.IDS)if(WidgetBoard.on(prefs,id)&&(inputs||!id.equals("inputs"))&&(Suite.linked||!id.equals("tivi"))&&(!id.equals("house")||House.ready&&!House.items(prefs).isEmpty()))n++;return n==0?"Off":L.p(n,"1 on","{0} on");}
    private String locationAbout(){
        Places.Place pinned=Places.pinned(prefs),now=Places.current(this,prefs);
        if(pinned!=null)return L.f("The forecast is for {0}. Choose Automatic to follow the TV's internet connection.",pinned.full());
        return now==null?L.t("Automatic finds your city from the TV's internet connection, with no location permission. Or search for any city.")
            :L.f("Automatic finds your city from the TV's internet connection, with no location permission: now {0}. Or search for any city.",now.full());
    }
    private void locationPicker(){new LocationPicker();}
    /** Settings → Weather location: Automatic, or any city found by name (Places). Results come as you type;
     *  Search on the keyboard puts it away and moves to the first city. */
    private final class LocationPicker {
        static final int SHOWN=5;
        final FrameLayout o=openOverlay(0xA6000000);
        final EditText field=new EditText(MainActivity.this);
        final LinearLayout list=new LinearLayout(MainActivity.this);
        final Runnable search=this::search;
        ArrayList<Places.Place> found;String status;int generation;boolean jump;
        LocationPicker(){
            FrameLayout panel=new FrameLayout(MainActivity.this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));panel.setClipChildren(false);
            // Near the top, not centred: the TV's keyboard covers the lower part of the screen, and the window does not pan.
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(520),px(152+(SHOWN+1)*46+14));lp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;lp.topMargin=px(28);o.addView(panel,lp);
            panel.addView(text("Weather location",22,Color.WHITE,"sans-serif-medium"),pos(472,30,24,24));
            panel.addView(text("Type a city to search, or let Luma find it from the TV's connection.",13,0xB3FFFFFF,"sans-serif"),pos(472,20,24,60));
            field.setSingleLine(true);field.setHint(L.t("Search for a city"));field.setHintTextColor(0x66FFFFFF);field.setTextColor(Color.WHITE);field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(17));
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});field.setPadding(px(16),0,px(16),0);
            field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            Runnable ring=()->{GradientDrawable bg=shape(0x1FFFFFFF,12);if(field.hasFocus())bg.setStroke(px(1.5f),Color.WHITE);field.setBackground(bg);};ring.run();
            field.setOnFocusChangeListener((v,f)->{ring.run();if(f)navigationSound(0);});
            panel.addView(field,pos(472,46,24,94));
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence c,int a,int b,int d){}
                public void onTextChanged(CharSequence c,int a,int b,int d){}
                public void afterTextChanged(android.text.Editable e){
                    root.removeCallbacks(search);generation++;
                    if(query().length()<2){found=null;status=null;rows();}else{status="Searching…";if(found==null)rows();root.postDelayed(search,350);}
                }});
            field.setOnEditorActionListener((v,action,e)->{
                if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH&&action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
                keyboard(false);
                if(query().length()<2)return true;
                if(found!=null&&!found.isEmpty()&&status==null)list.getChildAt(1).requestFocus();else{jump=true;root.removeCallbacks(search);search();}
                return true;});
            list.setOrientation(LinearLayout.VERTICAL);list.setClipChildren(false);list.setClipToPadding(false);panel.addView(list,pos(488,(SHOWN+1)*46,16,152));
            rows();
            // The automatic city may be out of date: look it up again while the picker is open.
            WidgetBoard.IO.execute(()->{Places.locate(prefs);root.post(()->{if(overlay==o)rows();});});
            if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
            root.post(()->{field.requestFocus();keyboard(true);});
        }
        String query(){return field.getText().toString().trim();}
        void keyboard(boolean show){
            android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(show)im.showSoftInput(field,0);else im.hideSoftInputFromWindow(field.getWindowToken(),0);
        }
        void search(){
            final int ticket=generation;final String q=query();if(q.length()<2)return;
            WidgetBoard.IO.execute(()->{
                ArrayList<Places.Place> result=null;try{result=Places.search(q);}catch(Exception ignored){}
                final ArrayList<Places.Place> done=result;
                root.post(()->{
                    if(overlay!=o||ticket!=generation)return; // closed, or the text changed meanwhile
                    found=done==null?new ArrayList<>():done;
                    status=done==null?"Can't search right now. Check the connection.":done.isEmpty()?L.f("No cities called “{0}”",q):null;
                    rows();
                    if(jump){jump=false;(found.isEmpty()?list.getChildAt(0):list.getChildAt(1)).requestFocus();}
                });
            });
        }
        /** Automatic first, then the search results (or, before a search, the pinned city). Focus stays on the
         *  same row when the list is rebuilt under it. */
        void rows(){
            View had=getCurrentFocus();int at=had!=null&&had.getParent()==list?list.indexOfChild(had):-1;
            list.removeAllViews();
            Places.Place pinned=Places.pinned(prefs),auto=Places.Place.parse(prefs.getString("place_auto",""));if(auto==null)auto=Places.zone(MainActivity.this);
            menuRow(list,auto==null?"Automatic":L.t("Automatic")+"  ·  "+auto.name,pinned==null,()->pick(null));
            List<Places.Place> shown=found!=null?found.subList(0,Math.min(SHOWN,found.size())):pinned!=null?Collections.singletonList(pinned):Collections.emptyList();
            for(Places.Place p:shown)menuRow(list,p.full(),p.same(pinned),()->pick(p));
            if(status!=null&&(found==null||found.isEmpty()||!status.startsWith("Searching"))){
                TextView t=text(status,14,0x99FFFFFF,"sans-serif");t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(px(18),0,px(18),0);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                list.addView(t,new LinearLayout.LayoutParams(-1,px(42)));
            }
            if(at>=0){int n=list.getChildCount();View v=null;for(int i=Math.min(at,n-1);i>=0&&v==null;i--)if(list.getChildAt(i).isFocusable())v=list.getChildAt(i);if(v!=null)v.requestFocus();}
        }
        void pick(Places.Place p){
            Places.pin(prefs,p);keyboard(false);closeOverlay(false);showPage("settings",false);controlsFocus(locationRow);
        }
    }
    private void widgetEditor(){new WidgetEditor();}
    /* ---------- Home Assistant (House) ---------- */
    private void houseSettings(){showPage("settings",false);controlsFocus(houseRow);}
    private void houseMenu(int at){
        menu(House.get(this).name(),new CharSequence[]{L.t("Choose what to show"),L.f("Tiles on a page: {0}",House.size(prefs)),L.f("Cinema scene: {0}",House.get(this).film().isEmpty()?L.t("None"):House.get(this).filmName()),L.t("Unlink this TV")},-1,choice->{
            if(choice==0)new HousePicker();
            else if(choice==1){
                CharSequence[] sizes=new CharSequence[House.SIZES.length];int now=0;for(int i=0;i<sizes.length;i++){sizes[i]=L.v(String.valueOf(House.SIZES[i]));if(House.SIZES[i]==House.size(prefs))now=i;}
                menu("Tiles on a page",sizes,now,i->{prefs.edit().putInt(House.SIZE,House.SIZES[i]).apply();houseSettings();});
            }else if(choice==2)filmChoice();
            else{House.get(this).unlink();houseSettings();}
        });
    }
    /** The scene or script behind Home's film button. Kept on this TV alone: another room has another scene. */
    private void filmChoice(){
        House house=House.get(this);FrameLayout o=openOverlay(0xA6000000);
        TextView wait=text("Asking Home Assistant…",16,Color.WHITE,"sans-serif");wait.setGravity(Gravity.CENTER);wait.setFocusable(true);wait.setDefaultFocusHighlightEnabled(false);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2);lp.gravity=Gravity.CENTER;o.addView(wait,lp);root.post(wait::requestFocus);
        WidgetBoard.IO.execute(()->{
            ArrayList<House.Entry> got=new ArrayList<>();String wrong=null;
            try{for(House.Entry e:house.list())if(e.thing.id.startsWith("scene.")||e.thing.id.startsWith("script."))got.add(e);if(got.isEmpty())wrong="Home Assistant has no scenes or scripts yet. Create one there, then choose it here.";}
            catch(House.Refused e){wrong="Home Assistant no longer knows this TV. Unlink it in Settings → Home, then link it again.";}
            catch(java.io.IOException|RuntimeException e){Diag.warn("House","scenes: "+e.getClass().getSimpleName());wrong="Home Assistant doesn't answer. Check that it's on, then try again.";}
            final String problem=wrong;
            root.post(()->{
                if(overlay!=o)return;closeOverlay(false);
                if(problem!=null){notice("Cinema scene",problem);return;}
                CharSequence[] names=new CharSequence[got.size()+1];names[0]=L.t("None");int now=0;
                for(int i=0;i<got.size();i++){House.Entry e=got.get(i);names[i+1]=L.v(e.thing.name+(e.area.isEmpty()?"":" · "+e.area));if(e.thing.id.equals(house.film()))now=i+1;}
                menu("Cinema scene",names,now,i->{if(i==0)house.film("","");else house.film(got.get(i-1).thing.id,got.get(i-1).thing.name);houseSettings();});
            });
        });
    }
    /** A code to scan: the phone opens Home Assistant's own sign-in page, and the TV gets its permission (House.Link). */
    private void houseLink(){
        FrameLayout o=openOverlay(0xF20B0B0D);
        TextView title=text("Link Home Assistant",30,Color.WHITE,"sans-serif-medium");title.setLetterSpacing(-.02f);o.addView(title,pos(560,40,48,92));
        TextView body=text("Looking for Home Assistant on your network…",15,0xD9FFFFFF,"sans-serif");body.setLineSpacing(px(5),1);o.addView(body,pos(520,96,48,146));
        TextView note=text("",12.5f,0x99FFFFFF,"sans-serif");note.setLineSpacing(px(4),1);o.addView(note,pos(520,60,48,226));
        EditText field=new EditText(this);field.setSingleLine(true);field.setText("homeassistant.local:8123");field.setTextColor(Color.WHITE);field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(17));field.setPadding(px(16),0,px(16),0);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Runnable ring=()->{GradientDrawable bg=shape(0x1FFFFFFF,12);if(field.hasFocus())bg.setStroke(px(1.5f),Color.WHITE);field.setBackground(bg);};ring.run();field.setOnFocusChangeListener((v,f)->ring.run());
        field.setVisibility(View.GONE);o.addView(field,pos(420,46,48,226));
        FrameLayout plate=new FrameLayout(this);plate.setBackground(shape(Color.WHITE,22));plate.setVisibility(View.GONE);o.addView(plate,pos(236,236,652,104));
        ImageView code=new ImageView(this);plate.addView(code,pos(208,208,14,14));
        TextView address=text("",10.5f,0x99FFFFFF,"monospace");address.setGravity(Gravity.CENTER);address.setSingleLine(true);address.setTextDirection(View.TEXT_DIRECTION_LTR);o.addView(address,pos(300,18,620,352));
        House.Link[] link=new House.Link[1];
        link[0]=House.get(this).new Link(url->{
                if(overlay!=o)return;field.setVisibility(View.GONE);plate.setVisibility(View.VISIBLE);code.setImageBitmap(Qr.art(url,px(208)));address.setText(L.v(url.replaceFirst("^http://","")));
                body.setText("Scan the code with a phone on the same network, then sign in to Home Assistant there. The TV never sees your password.");
                note.setText(L.f("Found: {0} ({1}). Every TV is linked on its own, and you can remove it from your profile in Home Assistant.",link[0].title(),link[0].address()));
            },()->{
                if(overlay!=o)return;body.setText("Home Assistant wasn't found. Type its address, as you open it in a browser at home.");field.setVisibility(View.VISIBLE);field.requestFocus();
            },()->{if(overlay!=o)return;closeOverlay(false);houseSettings();root.post(()->new HousePicker());}
            ,()->{if(overlay==o)body.setText("That didn't work. Scan the code again and sign in to Home Assistant.");});
        field.setOnEditorActionListener((v,action,e)->{
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0);
            body.setText("Looking for Home Assistant on your network…");link[0].use(field.getText().toString(),"Home Assistant");return true;});
        overlayCancel=()->link[0].stop();
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);o.addView(list,pos(140,42,48,420));
        View cancel=menuRow(list,"Cancel",false,()->closeOverlay(true));((TextView)cancel).setGravity(Gravity.CENTER);root.post(cancel::requestFocus);
        link[0].start();
    }
    /** What the House widget shows. On the left the kinds, on the right the things of that kind by room: OK chooses one.
     *  Under Chosen, Hold OK picks one up and Up and Down move it. */
    private final class HousePicker {
        final String[] KIND_NAMES={"Lights","Switches","Blinds and curtains","Scenes","Scripts and buttons","Cameras","Sensors","Contacts and alerts","Climate","Fans","Locks","Alarm"};
        final FrameLayout o=openOverlay(0xB3000000);
        final ArrayList<String> chosen=House.items(prefs),kinds=new ArrayList<>();
        final HashMap<String,House.Entry> known=new HashMap<>();
        final ArrayList<House.Entry> all=new ArrayList<>(),shown=new ArrayList<>();
        final TextView hint,sum,wait;final ListView left,right;
        String kind="",moving;boolean ignoreUp;
        HousePicker(){
            overlayCancel=()->root.post(MainActivity.this::houseSettings);
            FrameLayout panel=new FrameLayout(MainActivity.this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(800),px(470));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
            panel.addView(text("What to show from Home Assistant",24,Color.WHITE,"sans-serif-medium"),pos(520,32,28,24));
            hint=text("",13,0xB3FFFFFF,"sans-serif");hint.setSingleLine(true);panel.addView(hint,pos(744,18,29,60));
            sum=text("",13,0xB3FFFFFF,"sans-serif-medium");sum.setGravity(Gravity.END);sum.setSingleLine(true);panel.addView(sum,pos(220,18,552,34));
            left=list();right=list();panel.addView(left,pos(250,368,20,90));panel.addView(right,pos(500,368,280,90));
            wait=text("Asking Home Assistant…",15,0xB3FFFFFF,"sans-serif");panel.addView(wait,pos(744,60,29,110));
            left.setAdapter(new Rows(){
                public int getCount(){return all.isEmpty()?0:kinds.size();}
                void fill(Row row,int i){String k=kinds.get(i);int n=0,on=0;for(House.Entry e:all)if(e.thing.kind().equals(k)){n++;if(chosen.contains(e.thing.id))on++;}
                    row.set(k.isEmpty()?L.t("Chosen"):L.t(KIND_NAMES[Arrays.asList(House.KINDS).indexOf(k)]),"",k.isEmpty()?String.valueOf(chosen.size()):on>0?on+" / "+n:String.valueOf(n),on>0,k.equals(kind));}});
            right.setAdapter(new Rows(){
                public int getCount(){return shown.size();}
                void fill(Row row,int i){House.Entry e=shown.get(i);boolean m=e.thing.id.equals(moving);String says=House.get(MainActivity.this).says(e.thing);
                    row.set(e.thing.name,e.area.isEmpty()?says:e.area+" · "+says,m?"≡":chosen.contains(e.thing.id)?"✓":"",true,m);}});
            left.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> a,View v,int i,long id){if(!left.hasFocus())return;navigationSound(i);pick(kinds.get(i));}
                public void onNothingSelected(AdapterView<?> a){}});
            left.setOnItemClickListener((a,v,i,id)->{if(!shown.isEmpty())right.requestFocus();});
            left.setOnKeyListener((v,code,e)->{if(L.mirror(code)!=KeyEvent.KEYCODE_DPAD_RIGHT)return L.mirror(code)==KeyEvent.KEYCODE_DPAD_LEFT;if(e.getAction()==KeyEvent.ACTION_DOWN&&!shown.isEmpty()){right.requestFocus();right.setSelection(0);}return true;});
            right.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> a,View v,int i,long id){if(right.hasFocus()&&moving==null)navigationSound(i);}
                public void onNothingSelected(AdapterView<?> a){}});
            right.setOnItemClickListener((a,v,i,id)->{if(moving!=null)return;sound();String it=shown.get(i).thing.id;if(!chosen.remove(it))chosen.add(it);save();});
            right.setOnItemLongClickListener((a,v,i,id)->{String it=shown.get(i).thing.id;if(!kind.isEmpty()||!chosen.contains(it))return false;sound();moving=it;ignoreUp=true;refresh();return true;});
            right.setOnKeyListener((v,code,e)->{
                boolean down=e.getAction()==KeyEvent.ACTION_DOWN;
                if(moving==null){int k=L.mirror(code);if(k!=KeyEvent.KEYCODE_DPAD_LEFT)return k==KeyEvent.KEYCODE_DPAD_RIGHT;if(down){showKind();}return true;}
                if(code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER||code==KeyEvent.KEYCODE_BACK){if(!down){if(ignoreUp&&code!=KeyEvent.KEYCODE_BACK)ignoreUp=false;else{moving=null;sound();refresh();}}return true;}
                if(code==KeyEvent.KEYCODE_DPAD_UP||code==KeyEvent.KEYCODE_DPAD_DOWN){if(down)move(code==KeyEvent.KEYCODE_DPAD_UP?-1:1);return true;}
                return code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT;});
            View.OnFocusChangeListener focus=(v,f)->{((ListView)v).invalidateViews();refresh();};left.setOnFocusChangeListener(focus);right.setOnFocusChangeListener(focus);
            panel.setFocusable(true);root.post(()->{if(overlay==o&&all.isEmpty())panel.requestFocus();}); // Back works while it loads
            if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
            WidgetBoard.IO.execute(()->{
                ArrayList<House.Entry> got=null;boolean refused=false;try{got=House.get(MainActivity.this).list();}catch(House.Refused e){refused=true;}catch(java.io.IOException|RuntimeException e){Diag.warn("House","list: "+e.getClass().getSimpleName());}
                final ArrayList<House.Entry> found=got;final boolean gone=refused;
                root.post(()->{
                    if(overlay!=o)return;
                    if(found==null||found.isEmpty()){wait.setText(gone?"Home Assistant no longer knows this TV. Unlink it in Settings → Home, then link it again.":found==null?"Home Assistant doesn't answer. Check that it's on, then try again.":"Home Assistant has nothing to show here yet.");return;}
                    all.addAll(found);for(House.Entry e:all)known.put(e.thing.id,e);
                    kinds.add("");for(String k:House.KINDS)for(House.Entry e:all)if(e.thing.kind().equals(k)){kinds.add(k);break;}
                    wait.setVisibility(View.GONE);panel.setFocusable(false);String first=chosen.isEmpty()?kinds.get(1):"";
                    pick(first);showKind();
                });
            });
        }
        ListView list(){
            ListView l=new ListView(MainActivity.this);l.setDivider(null);l.setSelector(new android.graphics.drawable.ColorDrawable(0));l.setVerticalScrollBarEnabled(false);l.setItemsCanFocus(false);l.setSoundEffectsEnabled(false);
            l.setOverScrollMode(View.OVER_SCROLL_NEVER);l.setVerticalFadingEdgeEnabled(true);l.setFadingEdgeLength(px(28));l.setDefaultFocusHighlightEnabled(false);l.setCacheColorHint(0);return l;
        }
        /** Focus on the kinds, with the one above in sight. */
        void showKind(){int i=kinds.indexOf(kind);left.requestFocus();left.setSelectionFromTop(i,i>0?px(54):0);}
        void pick(String k){
            kind=k;shown.clear();
            if(k.isEmpty())for(String id:chosen){House.Entry e=known.get(id);shown.add(e!=null?e:new House.Entry(House.get(MainActivity.this).thing(id),""));}
            else for(House.Entry e:all)if(e.thing.kind().equals(k))shown.add(e);
            right.setSelection(0);refresh();
        }
        void move(int by){
            int i=chosen.indexOf(moving),to=i+by;if(to<0||to>=chosen.size())return;Collections.swap(chosen,i,to);
            shown.clear();for(String id:chosen){House.Entry e=known.get(id);shown.add(e!=null?e:new House.Entry(House.get(MainActivity.this).thing(id),""));}
            navigationSound(to);save();right.setSelectionFromTop(to,Math.max(0,Math.min(right.getHeight()-px(54),px(54)*Math.min(to,3))));
        }
        void save(){prefs.edit().putString(House.ITEMS,String.join(",",chosen)).apply();refresh();}
        void refresh(){
            HouseWidget.plan(prefs);int pages=HouseWidget.plan.size();
            sum.setText(chosen.isEmpty()?"":L.v(L.p(chosen.size(),"1 chosen","{0} chosen")+" · "+L.p(pages,"1 page","{0} pages")));
            hint.setText(moving!=null?"Up and Down move it. OK puts it down.":kind.isEmpty()?"OK removes it or puts it back. Hold OK to move it.":"OK chooses it. A camera takes the room of two tiles.");
            ((BaseAdapter)left.getAdapter()).notifyDataSetChanged();((BaseAdapter)right.getAdapter()).notifyDataSetChanged();
        }
        abstract class Rows extends BaseAdapter {
            public Object getItem(int i){return i;}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){Row row=old instanceof Row?(Row)old:new Row((ListView)parent);fill(row,i);return row;}
            abstract void fill(Row row,int i);
        }
        /** A row draws itself as the list selects it: the list holds the focus, not its rows. */
        final class Row extends FrameLayout {
            final ListView list;final View back;final TextView name,sub,end;boolean mark,held;
            Row(ListView list){
                super(MainActivity.this);this.list=list;float w=list==left?250:500;boolean one=list==left;
                back=new View(MainActivity.this);addView(back,pos(w-16,48,8,3));
                name=text("",14.5f,Color.WHITE,"sans-serif-medium");name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER_VERTICAL);addView(name,one?pos(w-100,48,24,3):pos(w-90,20,24,9));
                sub=text("",11.5f,0x99FFFFFF,"sans-serif");sub.setSingleLine(true);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);addView(sub,pos(w-90,16,24,30));
                end=text("",one?12.5f:17,Color.WHITE,"sans-serif-medium");end.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);addView(end,pos(60,48,w-84,3));
                setLayoutParams(new AbsListView.LayoutParams(-1,px(54)));
            }
            void set(String n,String s,String e,boolean mark,boolean held){this.mark=mark;this.held=held;name.setText(L.v(n));sub.setText(L.v(s));end.setText(L.v(e));setContentDescription(n+(s.isEmpty()?"":", "+s));paint();}
            @Override public void setSelected(boolean on){super.setSelected(on);paint();}
            void paint(){
                if(end==null)return;boolean lit=isSelected()&&list.hasFocus();int ink=lit?Theme.dark().onFocus:Color.WHITE;
                back.setBackground(shape(lit?Theme.dark().focusFill:held?0x2EFFFFFF:0x14FFFFFF,14));name.setTextColor(ink);sub.setTextColor(lit?Theme.alpha(ink,0xB3):0x99FFFFFF);
                end.setTextColor(lit?ink:mark?Theme.dark().primary:0x99FFFFFF);
            }
        }
    }
    /** A camera on the whole screen: a new picture about every second. OK or Back closes it. */
    private void cameraScreen(House.Thing camera){
        FrameLayout o=openOverlay(0xFF000000);
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);o.addView(image,new FrameLayout.LayoutParams(-1,-1));
        TextView wait=text("Opening the camera…",15,0xB3FFFFFF,"sans-serif");wait.setGravity(Gravity.CENTER);o.addView(wait,new FrameLayout.LayoutParams(-1,-1));
        TextView name=text(L.v(camera.name),16,Color.WHITE,"sans-serif-medium");name.setShadowLayer(px(8),0,px(1),0x55000000);o.addView(name,pos(700,24,48,490));
        o.setFocusable(true);o.setFocusableInTouchMode(true);o.setDefaultFocusHighlightEnabled(false);o.setOnClickListener(v->closeOverlay(false));root.post(o::requestFocus);
        new Runnable(){int missed;public void run(){
            if(overlay!=o)return;if(!started){root.postDelayed(this,1000);return;}long from=SystemClock.uptimeMillis();
            WidgetBoard.IO.execute(()->{Bitmap b=House.get(MainActivity.this).picture(camera.id,root.getWidth(),root.getHeight());
                root.post(()->{if(overlay!=o)return;if(b!=null){missed=0;image.setImageBitmap(b);wait.setVisibility(View.GONE);}else if(++missed>2){wait.setText("The camera doesn't answer.");wait.setVisibility(View.VISIBLE);}
                    root.postDelayed(this,Math.max(200,1000-(SystemClock.uptimeMillis()-from)));});});
        }}.run();
    }
    /** Settings → Home widgets. OK turns a widget on or off; Hold OK picks it up, Up and Down move it, OK or Back
     *  puts it down. On the right, miniature pages show how the widgets fill Home, updated with every change. */
    private final class WidgetEditor {
        final ArrayList<String> order=WidgetBoard.order(prefs);
        final HashSet<String> off=new HashSet<>();
        final HashMap<String,Runnable> paints=new HashMap<>();
        final LinearLayout list=new LinearLayout(MainActivity.this);
        final FrameLayout pages=new FrameLayout(MainActivity.this);
        final TextView hint;
        String moving;boolean ignoreUp;
        WidgetEditor(){
            for(String id:prefs.getString("widget_off","").split(","))if(!id.isEmpty())off.add(id);
            FrameLayout o=openOverlay(0xB3000000);
            overlayCancel=()->root.post(()->{showPage("settings",false);controlsFocus(widgetsRow);});
            FrameLayout panel=new FrameLayout(MainActivity.this);panel.setBackground(shape(Theme.panel(),24));panel.setElevation(px(Theme.lift(24)));panel.setClipChildren(false);
            float h=Math.max(440,98+order.size()*54+20); // grows with the number of widgets
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(px(760),px(h));lp.gravity=Gravity.CENTER;o.addView(panel,lp);
            panel.addView(text("Home widgets",24,Color.WHITE,"sans-serif-medium"),pos(420,32,28,26));
            hint=text("",13,0xB3FFFFFF,"sans-serif");hint.setSingleLine(true);panel.addView(hint,pos(420,18,29,64));setHint();
            list.setOrientation(LinearLayout.VERTICAL);list.setClipChildren(false);list.setClipToPadding(false);list.setPadding(px(8),0,px(8),0);
            panel.addView(list,pos(436,order.size()*54,20,98));
            pages.setClipChildren(false);panel.addView(pages,pos(262,370,472,34));
            for(String id:order)list.addView(row(id),rowParams());
            drawPages();
            if(motion()){panel.setScaleX(.96f);panel.setScaleY(.96f);panel.animate().scaleX(1).scaleY(1).setDuration(360).setInterpolator(spring).start();}
            root.post(()->list.getChildAt(0).requestFocus());
        }
        LinearLayout.LayoutParams rowParams(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,px(48));p.bottomMargin=px(6);return p;}
        final boolean inputs=!InputsWidget.list(MainActivity.this).isEmpty();
        boolean available(String id){return id.equals("inputs")?inputs:id.equals("tivi")?Suite.linked:!id.equals("house")||House.ready&&!House.items(prefs).isEmpty();}
        void setHint(){hint.setText(moving!=null?"Up and Down move it. OK puts it down.":"OK turns a widget on or off. Hold OK to move it.");}
        GradientDrawable oval(int color){GradientDrawable d=new GradientDrawable();d.setShape(GradientDrawable.OVAL);d.setColor(color);return d;}
        View row(String id){
            FrameLayout row=new FrameLayout(MainActivity.this);row.setFocusable(true);row.setFocusableInTouchMode(true);row.setSoundEffectsEnabled(false);row.setClipChildren(false);
            row.setContentDescription(L.t(WidgetBoard.title(id)));
            View disc=new View(MainActivity.this);row.addView(disc,pos(32,32,12,11));
            Glyph glyph=new Glyph(MainActivity.this).kind(WidgetBoard.glyph(id));row.addView(glyph,pos(18,18,19,18));
            TextView name=text(WidgetBoard.title(id),15,Color.WHITE,"sans-serif-medium");row.addView(name,pos(280,19,56,9));
            TextView about=text(available(id)?WidgetBoard.about(id):id.equals("inputs")?"Only on TVs: a TV stick has no HDMI inputs.":id.equals("house")?"Link Home Assistant in Settings → Home first.":"Install the TiVì app to add your channels.",11.5f,0x99FFFFFF,"sans-serif");
            about.setSingleLine(true);about.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(about,pos(288,15,56,31));
            View track=new View(MainActivity.this),knob=new View(MainActivity.this);row.addView(track,pos(40,24,368,15));row.addView(knob,pos(20,20,370,17));
            TextView grip=text("≡",22,Theme.dark().onFocus,"sans-serif-medium");grip.setGravity(Gravity.CENTER);grip.setAlpha(0);row.addView(grip,pos(40,24,368,13));
            Runnable paint=()->{
                boolean f=row.hasFocus(),m=id.equals(moving),lit=f||m,on=!off.contains(id)&&available(id);
                row.setBackground(shape(lit?Theme.dark().focusFill:0x14FFFFFF,16));
                name.setTextColor(lit?Theme.dark().onFocus:Color.WHITE);about.setTextColor(lit?Theme.alpha(Theme.dark().onFocus,0xB3):0x99FFFFFF);
                disc.setBackground(oval(on?Theme.dark().primary:lit?Theme.now.beam?0x33FFFFFF:0x1A000000:0x26FFFFFF));glyph.color(on?Theme.dark().onPrimary:lit?Theme.dark().onFocus:0xCCFFFFFF);
                track.setBackground(shape(Theme.track(Theme.dark(),on,lit&&!Theme.now.beam),12));knob.setBackground(shape(Theme.knob(Theme.dark(),on),10));
                float x=on?px(L.rtl()?-16:16):0;knob.animate().cancel();if(motion())knob.animate().translationX(x).setDuration(260).setInterpolator(spring).start();else knob.setTranslationX(x);
                track.setAlpha(m?0:1);knob.setAlpha(m?0:1);grip.setAlpha(m?1:0);
                row.setAlpha(available(id)?1:.5f);
            };
            paints.put(id,paint);paint.run();
            row.setOnFocusChangeListener((v,f)->{paint.run();lift(row,f);if(f)navigationSound(list.indexOfChild(row));});
            row.setOnClickListener(v->{
                if(moving!=null)return;sound();
                if(!available(id)){row.animate().cancel();row.setTranslationX(0);if(motion())row.animate().translationX(px(6)).setDuration(70).withEndAction(()->row.animate().translationX(0).setDuration(320).setInterpolator(new OvershootInterpolator(3f)).start()).start();return;}
                if(!off.remove(id))off.add(id);save();paint.run();drawPages();
            });
            row.setOnLongClickListener(v->{sound();moving=id;ignoreUp=true;setHint();paint.run();lift(row,true);return true;});
            row.setOnKeyListener((v,key,e)->{
                if(!id.equals(moving))return false;
                boolean down=e.getAction()==KeyEvent.ACTION_DOWN;
                if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BACK){if(!down){if(ignoreUp&&key!=KeyEvent.KEYCODE_BACK)ignoreUp=false;else drop(row);}return true;}
                if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN){if(down)move(row,id,key==KeyEvent.KEYCODE_DPAD_UP?-1:1);return true;}
                return key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT;
            });
            return row;
        }
        void lift(View row,boolean f){
            boolean m=moving!=null&&row.hasFocus();float s=m?1.045f:f?1.02f:1;row.animate().cancel();
            if(motion())row.animate().scaleX(s).scaleY(s).setDuration(300).setInterpolator(spring).start();else{row.setScaleX(s);row.setScaleY(s);}
            row.setElevation(px(Theme.lift(m?22:f?10:0)));row.setTranslationZ(px(m?10:0));
        }
        /** Swaps the picked-up row with its neighbour. The neighbour moves in the list (the focused row stays
         *  attached, so it keeps focus) and both glide from their old places. */
        void move(View row,String id,int d){
            int i=order.indexOf(id),j=i+d;if(j<0||j>=order.size())return;
            View other=list.getChildAt(j);int rowTop=row.getTop(),otherTop=other.getTop();
            Collections.swap(order,i,j);list.removeView(other);list.addView(other,i,rowParams());
            for(View v:new View[]{row,other}){float from=v==row?rowTop-otherTop:otherTop-rowTop;v.animate().cancel();v.setTranslationY(from);
                if(motion())v.animate().translationY(0).setDuration(300).setInterpolator(ease).start();else v.setTranslationY(0);}
            row.animate().scaleX(1.045f).scaleY(1.045f).setDuration(300).start();
            navigationSound(j);save();drawPages();
        }
        void drop(View row){moving=null;sound();setHint();for(Runnable r:paints.values())r.run();lift(row,true);save();}
        void save(){WidgetBoard.save(prefs,order,off);}
        /** Miniature Home pages: the greeting, the widgets of each page, and the apps that stay underneath. */
        void drawPages(){
            pages.removeAllViews();
            pages.addView(text("Your Home",13,0x99FFFFFF,"sans-serif-medium"),pos(240,16,2,0));
            ArrayList<ArrayList<String>> layout=WidgetBoard.pages(prefs,inputs);
            if(layout.isEmpty()){TextView t=text("Only the greeting and your apps.",12.5f,0x80FFFFFF,"sans-serif");pages.addView(t,pos(250,18,2,30));return;}
            float mw=122,mh=69,k=(mw-16)/WidgetBoard.ROW_W;
            for(int p=0;p<Math.min(6,layout.size());p++){
                float x=(p%2)*(mw+14),y=28+(p/2)*(mh+30);
                FrameLayout mini=new FrameLayout(MainActivity.this);GradientDrawable bg=shape(0x14FFFFFF,8);bg.setStroke(Math.max(1,px(.8f)),0x26FFFFFF);mini.setBackground(bg);
                pages.addView(mini,pos(mw,mh,x,y));
                View g1=new View(MainActivity.this);g1.setBackground(shape(0x66FFFFFF,1.5f));mini.addView(g1,pos(30,3.5f,8,8));
                View g2=new View(MainActivity.this);g2.setBackground(shape(0x33FFFFFF,1.5f));mini.addView(g2,pos(20,2.5f,8,14));
                ArrayList<String> ids=layout.get(p);
                    float bx=8;
                    for(String id:ids){float bw=WidgetBoard.width(id)*k;View b=new View(MainActivity.this);b.setBackground(shape(0x33FFFFFF,3));mini.addView(b,pos(bw,24,bx,24));
                        Glyph g=new Glyph(MainActivity.this).kind(WidgetBoard.glyph(id)).color(0xD9FFFFFF);mini.addView(g,pos(12,12,bx+bw/2-6,30));bx+=bw+WidgetBoard.GAP*k;}
                float aw=(mw-16-5*3)/6f;for(int a=0;a<6;a++){View app=new View(MainActivity.this);app.setBackground(shape(0x26FFFFFF,2));mini.addView(app,pos(aw,9,8+a*(aw+3),mh-15));}
                ArrayList<String> names=new ArrayList<>();for(String id:ids)names.add(L.t(WidgetBoard.title(id)));
                TextView label=text(String.join(" · ",names),11,0xA6FFFFFF,"sans-serif");
                label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);pages.addView(label,pos(mw,15,x+1,y+mh+6));
            }
        }
    }
    @SuppressWarnings("unchecked") private void controlsFocus(int i) { root.post(()-> { Object tag=content.getTag(); if(!(tag instanceof ArrayList))return;
        View row=((ArrayList<View>)tag).get(i);selectCategory((Integer)((View)row.getParent()).getTag());row.requestFocus(); }); }
    private void chooseHomeLayout(int settingsRow){
        menu("Home layout",HOME_LAYOUTS,homeLayout(),index->{
            prefs.edit().putInt(HOME_LAYOUT,index).apply();showPage("settings",false);controlsFocus(settingsRow);
        });
    }
    private boolean settingEnabled(String key){return key.equals("motion")?motion():prefs.getBoolean(key,true);}
    /** A settings row as TiVì draws it: its name, what it does, and a value or a switch at the end. */
    private SettingRow option(LinearLayout parent,String title,java.util.function.Supplier<String> value,String toggle,Runnable action,Runnable describe) {
        SettingRow row=new SettingRow(title,value,toggle,describe);
        row.setOnFocusChangeListener((v,f)->{row.paint();row.animate().cancel();if(motion())row.animate().scaleX(f?1.02f:1).scaleY(f?1.02f:1).setDuration(300).setInterpolator(spring).start();else{row.setScaleX(1);row.setScaleY(1);}if(f){row.refresh();navigationSound(parent.indexOfChild(row));reveal(row);}});
        row.setOnClickListener(v->{sound();
            if(toggle!=null){prefs.edit().putBoolean(toggle,!settingEnabled(toggle)).apply();row.paint();}
            action.run();});
        row.setOnKeyListener((v,code,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;int key=L.mirror(code);
            if(key==KeyEvent.KEYCODE_DPAD_LEFT){settingsCategories.get(settingsCategory).requestFocus();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN){int step=key==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
                for(int i=parent.indexOfChild(row)+step;i>=0&&i<parent.getChildCount();i+=step)if(parent.getChildAt(i).isFocusable()){parent.getChildAt(i).requestFocus();break;}
                return true;}
            return key==KeyEvent.KEYCODE_DPAD_RIGHT;});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=px(12);parent.addView(row,lp);return row;
    }
    private final class SettingRow extends LinearLayout {
        private final TextView name,about,detail;private final View track,knob;private final ImageView image;
        private final java.util.function.Supplier<String> value;private final String toggle;private final Runnable describe;
        SettingRow(String title,java.util.function.Supplier<String> value,String toggle,Runnable describe){
            super(MainActivity.this);this.value=value;this.toggle=toggle;this.describe=describe;
            setGravity(Gravity.CENTER_VERTICAL);setPadding(px(16),px(10),px(16),px(10));setMinimumHeight(px(56));
            setFocusable(true);setFocusableInTouchMode(true);setSoundEffectsEnabled(false);setContentDescription(L.t(title));
            image=new ImageView(MainActivity.this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setClipToOutline(true);image.setBackground(shape(Theme.now.surfaceHigh,8));image.setVisibility(GONE);
            LayoutParams ip=new LayoutParams(px(112),px(56));ip.setMarginEnd(px(16));addView(image,ip);
            LinearLayout words=new LinearLayout(MainActivity.this);words.setOrientation(VERTICAL);addView(words,new LayoutParams(0,-2,1));
            name=text(title,14,ink(0xFF),"sans-serif-medium");name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(name,new LayoutParams(-1,-2));
            about=text("",12,ink(0xB3),"sans-serif");about.setLineSpacing(px(2),1);about.setVisibility(GONE);LayoutParams bp=new LayoutParams(-1,-2);bp.topMargin=px(4);words.addView(about,bp);
            detail=value==null?null:text("",14,Theme.now.primary,"sans-serif-medium");
            if(detail!=null){detail.setGravity(Gravity.END);detail.setMaxWidth(px(170));detail.setMaxLines(2);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);LayoutParams dp=new LayoutParams(-2,-2);dp.setMarginStart(px(14));addView(detail,dp);}
            track=new View(MainActivity.this);knob=new View(MainActivity.this);
            if(toggle!=null){FrameLayout sw=new FrameLayout(MainActivity.this);sw.addView(track,pos(48,28,0,0));sw.addView(knob,pos(20,20,4,4));LayoutParams sp=new LayoutParams(px(48),px(28));sp.setMarginStart(px(14));addView(sw,sp);}
            if(detail!=null)detail.setText(L.t(value.get()));
            paint();
        }
        /** Value, description and picture as they are now. */
        void refresh(){
            if(detail!=null)set(detail,L.t(value.get()));
            SettingRow before=telling;telling=this;describe.run();telling=before;
        }
        private void set(TextView view,CharSequence s){if(!android.text.TextUtils.equals(view.getText(),s))view.setText(s);}
        void tell(String body){set(about,L.t(body));about.setVisibility(body.isEmpty()?GONE:VISIBLE);}
        void picture(Bitmap b){image.setImageBitmap(b);image.setVisibility(VISIBLE);}
        void paint(){
            boolean f=hasFocus();int on=Theme.onFocus(light);
            setBackground(shape(f?Theme.focus(light):Theme.tint(light),16));name.setTextColor(f?on:ink(0xFF));about.setTextColor(f?Theme.alpha(on,0xB3):ink(0xB3));
            if(detail!=null)detail.setTextColor(f?on:Theme.now.primary);
            if(toggle==null)return;
            boolean set=settingEnabled(toggle);setSelected(set);track.setBackground(shape(Theme.track(Theme.now,set,f?Color.luminance(Theme.focus(light))>.5f:light),14));knob.setBackground(shape(Theme.knob(Theme.now,set),10));
            float x=set?px(L.rtl()?-20:20):0;knob.animate().cancel();if(motion()&&isAttachedToWindow())knob.animate().translationX(x).setDuration(260).setInterpolator(spring).start();else knob.setTranslationX(x);
        }
    }
    @Override public void onBackPressed() {
        if (overlay!=null) { closeOverlay(true); return; }
        if (!moving.isEmpty()) { putDown(false); return; }
        if (arranging) { showPage("settings",false);controlsFocus(arrangeRow); return; }
        if (!page.equals("home")) showPage("home",true);
        else if (board!=null && board.index>0) {board.showPage(0);tabs.get(0).requestFocus();}
        else if (scroll!=null && scroll.getScrollY()>0) {scroll.smoothScrollTo(0,0);if(!tiles.isEmpty())tiles.get(0).requestFocus();}
        else tabs.get(0).requestFocus();
    }

    private final class Tile extends FrameLayout {
        App app;
        Art art;
        final FrameLayout face;
        final Shine light;
        final GradientDrawable rim;
        final TextView label;
        final int index,columns,column;
        final float radius;
        final TileMotion movement;
        Tile(App item,int number,int columns,float k) {
            super(MainActivity.this);app=item;index=number;this.columns=columns;column=number%columns;
            setClipChildren(false);setClipToPadding(false);setFocusable(true);setFocusableInTouchMode(true);setSoundEffectsEnabled(false);
            face=new FrameLayout(MainActivity.this);radius=16*k;face.setClipToOutline(true);face.setElevation(px(Theme.lift(2)));face.setCameraDistance(px(900));
            light=new Shine();light.setAlpha(0);face.addView(light,new FrameLayout.LayoutParams(-1,-1));
            rim=Theme.rim(16*k,unit,MainActivity.this.light);rim.setAlpha(0);face.setForeground(rim);
            addView(face,pos(132*k,76*k,0,0));
            label=text("",Math.max(11.5f,13.5f*k),ink(0xFF),"sans-serif-medium");label.setGravity(Gravity.CENTER);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setAlpha(0);shadow(label,6);
            addView(label,pos(132*k+28,22,-14,76*k+12));
            movement=new TileMotion(this);show(app,new Art(app));
            setOnFocusChangeListener((v,f)-> {
                movement.focus(f);
                face.setElevation(px(Theme.lift(f?14:2)));rim.setAlpha(f?255:0);
                label.animate().cancel();if(motion())label.animate().alpha(f?1:0).translationY(f?0:-px(3)).setDuration(f?260:140).setInterpolator(ease).start();else label.setAlpha(f?1:0);
                setTranslationZ(px(f?20:0));held();
                if(f) {
                    selectApp(app);
                    if(index<columns) scroll.post(()->scroll.smoothScrollTo(0,0));
                    else if(shelfSteps){View row=(View)getParent();scroll.post(()->scroll.smoothScrollTo(0,row.getTop()-rows.getPaddingTop()));}
                    else requestRectangleOnScreen(new Rect(-px(12),-px(14),getWidth()+px(12),getHeight()+px(5)),false);
                }
            });
            setOnClickListener(v->{if(!moving.isEmpty())putDown(true);else if(arranging){sound();pickUp(app);}else launch(app);});
            setOnLongClickListener(v->{if(!moving.isEmpty())return true;sound();if(arranging)pickUp(app);else appMenu(app);return true;});
            setOnKeyListener((v,key,e)-> {
                if(app.pkg.equals(moving)&&arranged!=null&&key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT){
                    if(e.getAction()!=KeyEvent.ACTION_DOWN||e.getRepeatCount()%2==1)return true;
                    int k2=L.mirror(key),to=k2==KeyEvent.KEYCODE_DPAD_LEFT?index-1:k2==KeyEvent.KEYCODE_DPAD_RIGHT?index+1:k2==KeyEvent.KEYCODE_DPAD_UP?index-columns
                        :(index/columns+1)*columns<tiles.size()?Math.min(index+columns,tiles.size()-1):-1;
                    if(to>=0&&to<tiles.size()){navigationSound(to%columns*6/columns);swapApps(this,tiles.get(to));}
                    return true;
                }
                if(key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER) {
                    movement.press(e.getAction()==KeyEvent.ACTION_DOWN);return false;
                }
                if(e.getAction()!=KeyEvent.ACTION_DOWN) return false;
                if(key==KeyEvent.KEYCODE_DPAD_UP && index<columns){
                    int[] l=new int[2];getLocationOnScreen(l);float x=l[0]+getWidth()/2f;
                    View above=!page.equals("home")||board==null?null:board.nearest(x);
                    if(above!=null)above.requestFocus();else tabs.get(pageTab()).requestFocus();
                    return true;}
                int next=-1;
                int back=L.rtl()?KeyEvent.KEYCODE_DPAD_RIGHT:KeyEvent.KEYCODE_DPAD_LEFT,ahead=L.rtl()?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT;
                if(key==back && column>0) next=index-1;
                if(key==ahead && column<columns-1 && index+1<tiles.size()) next=index+1;
                // Down from a row onto a shorter last row lands on its last app.
                if(key==KeyEvent.KEYCODE_DPAD_DOWN && (index/columns+1)*columns<tiles.size()) next=Math.min(index+columns,tiles.size()-1);
                if(key==KeyEvent.KEYCODE_DPAD_UP && index>=columns) next=index-columns;
                if(next>=0){if(e.getRepeatCount()==0 || e.getRepeatCount()%2==0){homeGreeting=false;lastDirectionX=Integer.compare(next%columns,column)*(L.rtl()?-1:1);lastDirectionY=Integer.compare(next/columns,index/columns);navigationSound(next%columns*6/columns);tiles.get(next).requestFocus();}return true;}
                return key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_DOWN;
            });
        }
        /** Shows an app, with its picture (made for it, or taken from the tile it was on). */
        void show(App item,Art picture){
            app=item;art=picture;face.addView(art,0,new FrameLayout.LayoutParams(-1,-1));
            GradientDrawable bg=shape(app.color,radius);bg.setStroke(Math.max(1,px(.6f)),0x1FFFFFFF);face.setBackground(bg);
            art.setTranslationX(0);art.setTranslationY(0);setContentDescription(L.f("{0}. OK: open. Hold OK: organize app.",app.label));held();
        }
        /** Held in the hand: a thicker ring in the theme's accent, larger, with arrows beside its name. */
        void held(){
            boolean h=app.pkg.equals(moving)&&hasFocus();if(label==null)return;
            label.setText(L.v(h?"‹  "+app.label+"  ›":app.label));
            rim.setStroke(px(h?4.5f:Theme.now.beam?1.5f:3),h&&Theme.now.primary!=Theme.focus(MainActivity.this.light)?Theme.now.primary:Theme.frame(MainActivity.this.light));
            if(movement.held!=h){movement.held=h;movement.start();}
        }
        @Override protected void onDetachedFromWindow(){movement.stop();super.onDetachedFromWindow();}
    }

    /** Native property animations keep the static card artwork cached on the GPU. */
    private final class TileMotion {
        final Tile tile;
        boolean focused,pressed,held;
        TileMotion(Tile tile){this.tile=tile;}
        void focus(boolean value) {
            focused=value;pressed=false;
            if(value && motion()) {
                tile.face.animate().cancel();
                tile.face.setRotationY(-lastDirectionX*4.5f);tile.face.setRotationX(lastDirectionY*3f);
            }
            start();
            if(motion()) {
                tile.art.animate().cancel();
                float depthX=focused?px((tile.column-(tile.columns-1)/2f)*.7f*6/tile.columns*(L.rtl()?-1:1)):0;
                float depthY=focused?-px(1):0;
                if(focused){tile.art.setTranslationX(depthX-px(lastDirectionX*4.5f));tile.art.setTranslationY(depthY+px(lastDirectionY*3));tile.light.setTranslationX(px(lastDirectionX*12));}
                tile.art.animate().translationX(depthX).translationY(depthY).setDuration(520).setInterpolator(drift).start();
                tile.light.animate().translationX(focused?-depthX*2:0).alpha(focused?.6f:0).setDuration(580).setInterpolator(drift).start();
            }
        }
        void press(boolean down){pressed=down;start();}
        void start(){
            if(!motion()){snap();return;}
            tile.face.animate().cancel();tile.label.animate().cancel();tile.light.animate().cancel();
            float scale=(held?1.17f:focused?1.08f:1)-(pressed?.03f:0);
            tile.face.animate().scaleX(scale).scaleY(scale).translationY(focused?-px(3):0).rotationX(0).rotationY(0).setDuration(pressed?65:420).setInterpolator(pressed?ease:spring).withLayer().start();
            tile.label.animate().scaleX(focused?1.025f:1).scaleY(focused?1.025f:1).setDuration(260).setInterpolator(ease).start();
            tile.light.animate().alpha(focused?.6f:0).setDuration(200).setInterpolator(ease).start();
        }
        void stop(){tile.face.animate().cancel();tile.art.animate().cancel();tile.label.animate().cancel();tile.light.animate().cancel();}
        void snap(){
            stop();pressed=false;
            float scale=held?1.17f:focused?1.08f:1;
            tile.face.setScaleX(scale);tile.face.setScaleY(scale);tile.face.setTranslationY(focused?-px(3):0);tile.face.setRotationX(0);tile.face.setRotationY(0);
            tile.art.setTranslationX(0);tile.art.setTranslationY(0);tile.light.setTranslationX(0);tile.light.setAlpha(focused?.6f:0);
            tile.label.setScaleX(focused?1.025f:1);tile.label.setScaleY(focused?1.025f:1);
        }
    }

    private final class Art extends View {
        final App app; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF bounds=new RectF();Shader finish;float dw,dh;
        Art(App app) {super(MainActivity.this);this.app=app;}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            finish=new LinearGradient(0,0,0,w>0?h*px(132)/(float)w:h,new int[]{0x20FFFFFF,0x00FFFFFF,0x14000000},new float[]{0,.46f,1},Shader.TileMode.CLAMP);
        }
        @Override protected void onDraw(Canvas c) {
            // Logos are drawn for the large tile; smaller tiles scale the whole drawing.
            float k=getWidth()/(float)px(132);c.save();c.scale(k,k);
            float w=getWidth()/k,h=getHeight()/k;dw=w;dh=h;
            bounds.set(0,0,w,h);
            p.setColor(app.color);p.setShader(null);c.drawRoundRect(bounds,px(Theme.corner(16)),px(Theme.corner(16)),p);
            String pkg=app.pkg;
            if(pkg.equals("com.google.android.youtube.tv")) {
                float cx=w/2,cy=h/2;
                p.setColor(0xFFFF0033);bounds.set(cx-px(25),cy-px(17),cx+px(25),cy+px(17));c.drawRoundRect(bounds,px(10),px(10),p);
                p.setColor(Color.WHITE);Path path=new Path();path.moveTo(cx-px(5),cy-px(9));path.lineTo(cx+px(10),cy);path.lineTo(cx-px(5),cy+px(9));path.close();c.drawPath(path,p);
            } else if(pkg.equals("com.netflix.ninja")) {
                p.setTypeface(Typeface.create("sans-serif-black",Typeface.BOLD));p.setTextSize(px(54));p.setColor(0xFFE50914);p.setTextAlign(Paint.Align.CENTER);c.drawText("N",w/2,h/2+px(19),p);
            } else if(pkg.equals("com.soundcloud.android")) {
                drawIcon(c,app.icon,48);
            } else if(pkg.equals("com.ted.android.tv")) {
                p.setTypeface(Typeface.create("sans-serif-black",Typeface.BOLD));p.setTextSize(px(33));p.setTextAlign(Paint.Align.CENTER);p.setColor(0xFFFF302B);c.drawText("TED",w/2,h/2+px(12),p);
            } else if(pkg.equals("stream.tv.online")) {
                float cx=w/2,cy=h/2-px(2);
                p.setColor(Color.WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(2.5f));
                bounds.set(cx-px(27),cy-px(18),cx+px(27),cy+px(18));c.drawRoundRect(bounds,px(6),px(6),p);
                c.drawLine(cx,cy+px(18),cx,cy+px(25),p);c.drawLine(cx-px(10),cy+px(25),cx+px(10),cy+px(25),p);
                p.setStyle(Paint.Style.FILL);Path play=new Path();play.moveTo(cx-px(5),cy-px(9));play.lineTo(cx+px(10),cy);play.lineTo(cx-px(5),cy+px(9));play.close();c.drawPath(play,p);
            } else if(pkg.equals("com.phlox.tvwebbrowser")) {
                float cx=w/2,cy=h/2,r=px(26);
                p.setColor(0xF4FFFFFF);c.drawCircle(cx,cy,r,p);
                p.setColor(0xFFB4C6D6);p.setStrokeWidth(px(1));
                for(int tick=0;tick<24;tick++) {
                    double a=tick*Math.PI/12;float inner=r-px(tick%3==0?6:3);
                    c.drawLine(cx+(float)Math.cos(a)*inner,cy+(float)Math.sin(a)*inner,cx+(float)Math.cos(a)*(r-px(2)),cy+(float)Math.sin(a)*(r-px(2)),p);
                }
                c.save();c.rotate(38,cx,cy);
                Path needle=new Path();needle.moveTo(cx,cy-px(21));needle.lineTo(cx+px(5),cy);needle.lineTo(cx-px(5),cy);needle.close();p.setColor(0xFFE65E62);c.drawPath(needle,p);
                needle.reset();needle.moveTo(cx,cy+px(21));needle.lineTo(cx+px(5),cy);needle.lineTo(cx-px(5),cy);needle.close();p.setColor(0xFF42677F);c.drawPath(needle,p);c.restore();
            } else if(pkg.equals("com.google.android.vending") || pkg.equals("com.android.vending")) {
                drawIcon(c,app.icon,47);
            } else if(app.banner!=null) {
                float ratio=Math.min(w/app.banner.getWidth(),h/app.banner.getHeight());
                float bw=app.banner.getWidth()*ratio,bh=app.banner.getHeight()*ratio;
                bounds.set((w-bw)/2,(h-bh)/2,(w+bw)/2,(h+bh)/2);p.setAlpha(255);c.drawBitmap(app.banner,null,bounds,p);
            } else drawIcon(c,app.icon,48);
            bounds.set(0,0,w,h);float r=px(Theme.corner(16));
            if(Theme.now.beam){p.setShader(finish);c.drawRoundRect(bounds,r,r,p);p.setShader(null);}
            if(!Theme.now.beam){
                // A hairline, for a tile of the same colour as the background.
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(1)/k);p.setColor(Theme.alpha(Theme.now.text,0x24));float i=px(1)/k/2;bounds.inset(i,i);c.drawRoundRect(bounds,r-i,r-i,p);p.setStyle(Paint.Style.FILL);
            }
            c.restore();
        }
        private void drawIcon(Canvas c,Bitmap icon,float size) {float s=px(size);bounds.set((dw-s)/2,(dh-s)/2,(dw+s)/2,(dh+s)/2);p.setAlpha(255);c.drawBitmap(icon,null,bounds,p);}
    }

    /** A separate compositor layer keeps the icon display list static during focus. */
    private final class Shine extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Shine(){super(MainActivity.this);}
        @Override public boolean hasOverlappingRendering(){return false;}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            paint.setShader(new LinearGradient(-w*.4f,0,w*.95f,h,new int[]{0x00FFFFFF,0x40FFFFFF,0x00FFFFFF},new float[]{0,.5f,1},Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas canvas){if(!Theme.now.flat())canvas.drawRect(0,0,getWidth(),getHeight(),paint);}
    }

    /** The theme's own background, on a surface of its own: what moves above never draws it again. At half size, as
     *  it is only soft gradients, which is a quarter of the memory. */
    private final class Wallpaper extends SurfaceView implements SurfaceHolder.Callback {
        final HandlerThread thread=new HandlerThread("Luma scenery",android.os.Process.THREAD_PRIORITY_BACKGROUND);
        final Handler worker;
        Wallpaper(){
            super(MainActivity.this);thread.start();worker=new Handler(thread.getLooper());
            getHolder().setFormat(PixelFormat.RGBX_8888);
            android.util.DisplayMetrics screen=getResources().getDisplayMetrics();getHolder().setFixedSize(screen.widthPixels/2,screen.heightPixels/2);
            getHolder().addCallback(this);
        }
        @Override public void surfaceCreated(SurfaceHolder holder){}
        @Override public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){draw();}
        @Override public void surfaceDestroyed(SurfaceHolder holder){}
        /** Draws the theme in use now: on the first surface, on every new one, and when the theme changes. */
        void draw(){worker.post(()->{
            Canvas c=null;
            try{
                if(!getHolder().getSurface().isValid())return;
                c=getHolder().lockCanvas();if(c==null)return;
                Bitmap b=Theme.now.backdrop(c.getWidth(),c.getHeight());c.drawBitmap(b,0,0,null);b.recycle();
            }catch(IllegalStateException|IllegalArgumentException ignored){/* the surface can go while the TV sleeps */}
            finally{if(c!=null)try{getHolder().unlockCanvasAndPost(c);wallpaperMillis=SystemClock.uptimeMillis()-creationStarted;handler.postDelayed(revealUi,80); /* the compositor shows it a frame or two later */}catch(RuntimeException ignored){}}
        });}
    }
    static final class App {String pkg,label,description,tag;Bitmap icon,banner;int color;long updatedAt;}
    private int colorFor(String pkg) {
        if(pkg.contains("youtube.tv"))return 0xFFF6F5F5;
        if(pkg.contains("netflix"))return 0xFF141414;
        if(pkg.contains("soundcloud"))return 0xFFFF6900;
        if(pkg.contains("ted.android"))return 0xFFF5F5F5;
        if(pkg.contains("phlox"))return 0xFF304B6C;
        if(pkg.contains("stream.tv"))return 0xFF265EAF;
        if(pkg.contains("tvmusic"))return 0xFF26131B;
        if(pkg.contains("amazon"))return 0xFF142C3E;
        return 0xFF293341;
    }
    private String tagFor(String pkg) {
        if(pkg.contains("youtube.tv"))return "WATCH YOUR WAY";
        if(pkg.contains("netflix"))return "TIME FOR A GREAT STORY";
        if(pkg.contains("soundcloud")||pkg.contains("tvmusic"))return "THE SOUND OF YOUR EVENING";
        if(pkg.contains("ted.android"))return "IDEAS WORTH EXPLORING";
        if(pkg.contains("phlox"))return "A WINDOW TO YOUR WORLD";
        return "YOUR SPACE";
    }
    private String descriptionFor(String pkg) {
        if(pkg.contains("youtube.tv"))return "Favorite creators. New discoveries. A bigger screen.";
        if(pkg.contains("netflix"))return "Great stories. Even better evenings.";
        if(pkg.contains("soundcloud"))return "Find your sound. Set the mood.";
        if(pkg.contains("tvmusic"))return "The artists you love. The mood you are in.";
        if(pkg.contains("ted.android"))return "A new perspective can change everything.";
        if(pkg.contains("phlox"))return "The web, from the comfort of your sofa.";
        if(pkg.contains("disney"))return "Stories for every age, all in one place.";
        if(pkg.contains("spotify"))return "Your music and podcasts, on the big speakers.";
        if(pkg.contains("amazon"))return "Movies and series for your next great evening.";
        return "Your apps. Always within reach.";
    }
}
