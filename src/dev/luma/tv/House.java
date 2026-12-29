package dev.luma.tv;

import android.content.*;
import android.graphics.*;
import android.net.nsd.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Home Assistant, over the home network only. The TV is linked once with its own sign-in page, opened on a phone (Link):
 *  this TV keeps a refresh token for itself, never a password, and the token is not among the shared settings. While the
 *  House widget is on screen one web socket brings the state of the chosen things as it changes; without the widget
 *  nothing is connected. */
final class House {
    /** Shared with the other TVs (Suite.KEYS): what to show, and how many tiles a page has. */
    static final String ITEMS="house_items",SIZE="house_size";
    static final int[] SIZES={4,6,8};
    /** What the widget can show, in the order Settings lists it. */
    static final String[] KINDS={"light","switch","cover","scene","script","camera","sensor","binary_sensor","climate","fan","lock","alarm_control_panel"};
    enum Status{OFF,CONNECTING,ON,AWAY,REFUSED}

    /** A thing of the house, as last heard. */
    static final class Thing {
        final String id;String name="",state="";JSONObject more=new JSONObject();
        Thing(String id){this.id=id;}
        String kind(){return House.kind(id);}
        String type(){return more.optString("device_class","");}
        boolean gone(){return state.isEmpty()||state.equals("unavailable")||state.equals("unknown")&&!kind().equals("scene")&&!kind().equals("script");}
        boolean on(){switch(kind()){
            case "light":case "switch":case "fan":case "binary_sensor":case "script":return state.equals("on");
            case "cover":return state.equals("open")||state.equals("opening");
            case "lock":return state.equals("unlocked")||state.equals("open")||state.equals("jammed");
            case "climate":return !gone()&&!state.equals("off");
            case "alarm_control_panel":return !gone()&&!state.equals("disarmed");
            default:return false;}}
    }
    /** An entry of the list in Settings. */
    static final class Entry{final Thing thing;final String area;Entry(Thing thing,String area){this.thing=thing;this.area=area;}}
    static final class Refused extends IOException{Refused(){super("not linked any more");}}

    private static House one;
    /** This TV is linked: the widget has a place on Home. */
    static volatile boolean ready;
    static synchronized House get(Context c){if(one==null){one=new House(c.getApplicationContext());ready=one.linked();}return one;}
    private final Context app;private final SharedPreferences book;private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService send=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Luma house send");t.setDaemon(true);return t;});
    private House(Context app){this.app=app;book=app.getSharedPreferences("house",0);
        try{JSONObject o=new JSONObject(book.getString("names","{}"));for(Iterator<String> i=o.keys();i.hasNext();){String id=i.next();thing(id).name=o.getString(id);}}catch(JSONException ignored){}}

    static String kind(String id){int dot=id.indexOf('.');String k=dot<0?id:id.substring(0,dot);return k.equals("input_boolean")?"switch":k.equals("input_button")||k.equals("button")?"script":k;}
    static ArrayList<String> items(SharedPreferences prefs){ArrayList<String> out=new ArrayList<>();for(String id:prefs.getString(ITEMS,"").split(","))if(id.indexOf('.')>0&&!out.contains(id))out.add(id);return out;}
    static int size(SharedPreferences prefs){int s=prefs.getInt(SIZE,6);return s==4||s==8?s:6;}

    /* ---------- the link ---------- */
    boolean linked(){return book.contains("refresh");}
    String name(){return book.getString("name","Home Assistant");}
    private String url(){return book.getString("url","");}
    private String access;private long accessUntil;
    /** An access token, renewed when it is about to run out. Blocks. */
    private synchronized String access()throws IOException{
        if(access!=null&&SystemClock.elapsedRealtime()<accessUntil)return access;
        String refresh=book.getString("refresh",null);if(refresh==null)throw new Refused();
        JSONObject o=token(url(),"grant_type=refresh_token&refresh_token="+enc(refresh)+"&client_id="+enc(book.getString("client","")));
        return keep(o);
    }
    private String keep(JSONObject o)throws IOException{
        access=o.optString("access_token",null);if(access==null)throw new IOException("no token");
        accessUntil=SystemClock.elapsedRealtime()+Math.max(60,o.optLong("expires_in",1800)-120)*1000;return access;
    }
    private static JSONObject token(String url,String form)throws IOException{
        HttpURLConnection c=open(url+"/auth/token");
        try{
            c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
            try(OutputStream out=c.getOutputStream()){out.write(form.getBytes(StandardCharsets.UTF_8));}
            int code=c.getResponseCode();if(code==400||code==401||code==403)throw new Refused();
            if(code!=200)throw new IOException("token "+code);
            return new JSONObject(new String(all(c.getInputStream(),1<<16),StandardCharsets.UTF_8));
        }catch(JSONException e){throw new IOException(e);}finally{c.disconnect();}
    }
    private static HttpURLConnection open(String url)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(5000);c.setReadTimeout(10000);c.setInstanceFollowRedirects(false);return c;
    }
    private static String enc(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(UnsupportedEncodingException e){throw new IllegalStateException(e);}}
    static byte[] all(InputStream in,int most)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;
        while((n=in.read(b))>0){out.write(b,0,n);if(out.size()>most)throw new IOException("too long");}return out.toByteArray();
    }
    /** Forgets Home Assistant here, and asks it to forget this TV. */
    void unlink(){
        String url=url(),refresh=book.getString("refresh","");wanted=null;hangUp();
        synchronized(this){access=null;}book.edit().clear().apply();ready=false;things.clear();words.clear();setStatus(Status.OFF);
        send.execute(()->{try{HttpURLConnection c=open(url+"/auth/revoke");try{c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
            try(OutputStream out=c.getOutputStream()){out.write(("token="+enc(refresh)).getBytes(StandardCharsets.UTF_8));}c.getResponseCode();}finally{c.disconnect();}}catch(IOException ignored){}});
    }

    /** Finds Home Assistant on the network, then serves the address in the QR code: it sends the phone to Home Assistant's
     *  own sign-in page, which sends it back here with a one-time code. Everything it tells comes on the main thread. */
    final class Link {
        private final java.util.function.Consumer<String> shown;private final Runnable missing,done,failed;
        private NsdManager nsd;private NsdManager.DiscoveryListener looking;private WifiManager.MulticastLock lock;
        private ServerSocket server;private volatile String base,title;private volatile boolean over;
        private final String state=Long.toHexString(new SecureRandom().nextLong())+Long.toHexString(new SecureRandom().nextLong());
        private final Runnable late=()->{if(!over&&base==null)Link.this.missing.run();};
        /** shown: the address for the code; missing: none found, so type its address (use). */
        Link(java.util.function.Consumer<String> shown,Runnable missing,Runnable done,Runnable failed){this.shown=shown;this.missing=missing;this.done=done;this.failed=failed;}
        String title(){return title;}
        String address(){return base==null?"":base.replaceFirst("^https?://","");}
        void start(){
            main.postDelayed(late,8000);
            try{
                lock=((WifiManager)app.getSystemService(Context.WIFI_SERVICE)).createMulticastLock("luma house");lock.acquire();
            }catch(RuntimeException ignored){lock=null;}
            nsd=(NsdManager)app.getSystemService(Context.NSD_SERVICE);if(nsd==null)return;
            looking=new NsdManager.DiscoveryListener(){
                public void onServiceFound(NsdServiceInfo s){
                    try{nsd.resolveService(s,new NsdManager.ResolveListener(){
                        public void onResolveFailed(NsdServiceInfo i,int error){}
                        public void onServiceResolved(NsdServiceInfo i){
                            String url=text(i,"internal_url");if(url.isEmpty())url=text(i,"base_url");
                            if(!url.startsWith("http")){if(i.getHost()==null)return;url="http://"+i.getHost().getHostAddress()+":"+i.getPort();}
                            String called=text(i,"location_name"),found=url;main.post(()->use(found,called.isEmpty()?"Home Assistant":called));
                        }});}catch(RuntimeException ignored){}
                }
                public void onServiceLost(NsdServiceInfo s){}
                public void onDiscoveryStarted(String type){}
                public void onDiscoveryStopped(String type){}
                public void onStartDiscoveryFailed(String type,int error){}
                public void onStopDiscoveryFailed(String type,int error){}
            };
            try{nsd.discoverServices("_home-assistant._tcp",NsdManager.PROTOCOL_DNS_SD,looking);}catch(RuntimeException e){looking=null;}
        }
        private String text(NsdServiceInfo i,String key){byte[] b=i.getAttributes().get(key);return b==null?"":new String(b,StandardCharsets.UTF_8).trim();}
        /** The Home Assistant at this address, found or typed. */
        void use(String url,String called){
            if(over||base!=null)return;
            String clean=url.trim().replaceFirst("/+$","");if(!clean.contains("://"))clean="http://"+clean;
            if(clean.startsWith("http://")&&clean.indexOf(':',7)<0)clean+=":8123";
            final String at=clean;base=at;title=called;quiet();
            send.execute(()->{
                try{
                    HttpURLConnection c=open(at+"/auth/providers");try{if(c.getResponseCode()!=200)throw new IOException("not Home Assistant");}finally{c.disconnect();}
                    String ip=Reports.ip();if(ip==null)throw new IOException("no network");
                    ServerSocket s=new ServerSocket();s.setReuseAddress(true);
                    try{s.bind(new InetSocketAddress(8127),4);}catch(IOException taken){s.close();s=new ServerSocket(0,4);}
                    server=s;if(over){s.close();return;}
                    String self="http://"+ip+":"+s.getLocalPort()+"/";final ServerSocket open=s;
                    Thread t=new Thread(()->{while(!open.isClosed())try(Socket c2=open.accept()){c2.setSoTimeout(5000);answer(c2,self);}catch(IOException|RuntimeException ignored){}},"Luma house link");t.setDaemon(true);t.start();
                    main.post(()->{if(!over)shown.accept(self);});
                }catch(IOException|RuntimeException e){main.post(()->{if(over)return;base=null;missing.run();});}
            });
        }
        private void answer(Socket c,String self)throws IOException{
            BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.US_ASCII),1024);
            char[] line=new char[2048];int n=0,ch;while((ch=in.read())>=0&&ch!='\n'&&n<line.length)line[n++]=(char)ch;
            String[] first=new String(line,0,n).trim().split(" ");String path=first.length>1&&first[0].equals("GET")?first[1]:"";
            for(int blank=1;blank<2&&(ch=in.read())>=0;)if(ch=='\n')blank++;else if(ch!='\r')blank=0; // the rest of the request's head
            if(path.equals("/")){
                reply(c,"302 Found","Location: "+base+"/auth/authorize?response_type=code&client_id="+enc(self)+"&redirect_uri="+enc(self+"done")+"&state="+state+"\r\n","");return;
            }
            if(!path.startsWith("/done?")){reply(c,"404 Not Found","","");return;}
            Map<String,String> q=new HashMap<>();for(String p:path.substring(6).split("&")){int e=p.indexOf('=');if(e>0)q.put(p.substring(0,e),URLDecoder.decode(p.substring(e+1),"UTF-8"));}
            if(!state.equals(q.get("state"))||q.get("code")==null||over){reply(c,"400 Bad Request","","");return;}
            boolean good=false;
            try{
                JSONObject o=token(base,"grant_type=authorization_code&code="+enc(q.get("code"))+"&client_id="+enc(self));String refresh=o.optString("refresh_token","");
                if(!refresh.isEmpty()){synchronized(House.this){keep(o);}status=Status.OFF;book.edit().putString("url",base).putString("client",self).putString("refresh",refresh).putString("name",title).commit();ready=good=true;}
            }catch(IOException ignored){}
            reply(c,"200 OK","","<!DOCTYPE html><html lang=\""+L.code()+"\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><body style=\"margin:0;min-height:90vh;display:grid;place-items:center;background:#0e0f13;color:#f1eff7;font:20px sans-serif;text-align:center\"><p style=\"padding:24px\">"
                +(good?L.t("Done. Now look at the TV."):L.t("That didn't work. Scan the code on the TV again."))+"</p>");
            boolean ok=good;main.post(()->{if(over)return;if(ok){stop();done.run();}else failed.run();});
        }
        private void reply(Socket c,String status,String head,String body)throws IOException{
            byte[] b=body.getBytes(StandardCharsets.UTF_8);OutputStream out=c.getOutputStream();
            out.write(("HTTP/1.1 "+status+"\r\n"+head+"Content-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Length: "+b.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(b);out.flush();
        }
        private void quiet(){
            main.removeCallbacks(late);if(looking!=null){try{nsd.stopServiceDiscovery(looking);}catch(RuntimeException ignored){}looking=null;}
            if(lock!=null){try{lock.release();}catch(RuntimeException ignored){}lock=null;}
        }
        void stop(){over=true;quiet();ServerSocket s=server;if(s!=null)try{s.close();}catch(IOException ignored){}}
    }

    /* ---------- the conversation ---------- */
    /** One web socket, signed in. Home Assistant speaks JSON in text frames; ours are masked, as clients' must be. */
    private final class Wire implements Closeable {
        private final Socket socket;private final DataInputStream in;private final OutputStream out;private int id;private final Random mask=new Random();
        Wire()throws IOException{
            URI u=URI.create(url());boolean tls="https".equals(u.getScheme());int port=u.getPort()>0?u.getPort():tls?443:80;String token=access();
            Socket s=new Socket();
            try{
                s.connect(new InetSocketAddress(u.getHost(),port),5000);
                if(tls){
                    javax.net.ssl.SSLSocket t=(javax.net.ssl.SSLSocket)((javax.net.ssl.SSLSocketFactory)javax.net.ssl.SSLSocketFactory.getDefault()).createSocket(s,u.getHost(),port,true);
                    javax.net.ssl.SSLParameters p=t.getSSLParameters();p.setEndpointIdentificationAlgorithm("HTTPS");t.setSSLParameters(p);t.startHandshake();s=t;
                }
                socket=s;s.setTcpNoDelay(true);s.setSoTimeout(15000);in=new DataInputStream(new BufferedInputStream(s.getInputStream(),16384));out=s.getOutputStream();
                byte[] key=new byte[16];new SecureRandom().nextBytes(key);
                out.write(("GET /api/websocket HTTP/1.1\r\nHost: "+u.getHost()+":"+port+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "+android.util.Base64.encodeToString(key,android.util.Base64.NO_WRAP)+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.flush();
                StringBuilder head=new StringBuilder();while(head.indexOf("\r\n\r\n")<0){int c=in.read();if(c<0||head.length()>8192)throw new IOException("no socket");head.append((char)c);}
                if(!head.toString().startsWith("HTTP/1.1 101"))throw new IOException("no socket");
                read(); // auth_required
                tell(new JSONObject().put("type","auth").put("access_token",token));
                String said=read().optString("type");if(said.equals("auth_invalid")){synchronized(House.this){access=null;}throw new IOException("sign-in refused");}
            }catch(JSONException e){s.close();throw new IOException(e);}catch(IOException|RuntimeException e){try{s.close();}catch(IOException ignored){}throw e;}
        }
        /** The next message. */
        JSONObject read()throws IOException{
            ByteArrayOutputStream whole=new ByteArrayOutputStream();
            while(true){
                int a=in.readUnsignedByte(),b=in.readUnsignedByte(),op=a&15;long n=b&127;if(n==126)n=in.readUnsignedShort();else if(n==127)n=in.readLong();
                if(n<0||n+whole.size()>24<<20||(b&128)!=0)throw new IOException("bad frame");
                byte[] data=new byte[(int)n];in.readFully(data);
                if(op==8)throw new EOFException("closed");
                if(op==9){frame(10,data);continue;}if(op==10)continue;
                if(op>2)throw new IOException("bad frame");
                whole.write(data,0,data.length);
                if((a&128)!=0)try{return new JSONObject(new String(whole.toByteArray(),StandardCharsets.UTF_8));}catch(JSONException e){throw new IOException(e);}
            }
        }
        synchronized int tell(JSONObject o)throws IOException{
            try{if(!"auth".equals(o.optString("type")))o.put("id",++id);}catch(JSONException e){throw new IOException(e);}
            frame(1,o.toString().getBytes(StandardCharsets.UTF_8));return id;
        }
        private synchronized void frame(int op,byte[] data)throws IOException{
            ByteArrayOutputStream f=new ByteArrayOutputStream(data.length+14);f.write(128|op);int n=data.length;
            if(n<126)f.write(128|n);else if(n<65536){f.write(128|126);f.write(n>>8);f.write(n);}else{f.write(128|127);for(int i=56;i>=0;i-=8)f.write((int)((long)n>>i));}
            byte[] m=new byte[4];mask.nextBytes(m);f.write(m,0,4);for(int i=0;i<n;i++)f.write(data[i]^m[i&3]);
            out.write(f.toByteArray());out.flush();
        }
        /** Asks and waits: the "result" member's value, or null when Home Assistant says no. */
        Object ask(JSONObject o)throws IOException{int mine=tell(o);while(true){JSONObject r=read();if(r.optInt("id")==mine&&"result".equals(r.optString("type")))return r.optBoolean("success")?r.opt("result"):null;}}
        @Override public void close(){try{socket.close();}catch(IOException ignored){}}
    }
    private static JSONObject say(String type)throws IOException{try{return new JSONObject().put("type",type);}catch(JSONException e){throw new IOException(e);}}

    /* ---------- the widget's live view ---------- */
    interface Listener{void house();}
    private final ArrayList<Listener> listeners=new ArrayList<>();
    private final Map<String,Thing> things=new ConcurrentHashMap<>();
    private final Map<String,String> words=new ConcurrentHashMap<>();private String wordsIn="";
    private volatile Status status=Status.OFF;private volatile List<String> wanted;private volatile Wire wire;private Thread live;
    private final Runnable tellAll=()->{for(Listener l:new ArrayList<>(listeners))l.house();};
    private final Runnable rest=()->{wanted=null;hangUp();};
    Status status(){return status;}
    private void setStatus(Status s){if(status!=s){status=s;changed();}}
    private void changed(){main.removeCallbacks(tellAll);main.post(tellAll);}
    Thing thing(String id){Thing t=things.get(id);if(t==null){t=new Thing(id);Thing was=things.putIfAbsent(id,t);if(was!=null)t=was;}return t;}
    /** Main thread. The listener hears of every change until stop. */
    void watch(Listener l,List<String> ids){
        if(!listeners.contains(l))listeners.add(l);main.removeCallbacks(rest);
        if(!linked()||ids.isEmpty())return;
        if(ids.equals(wanted)){synchronized(pause){if(live!=null){pause.notifyAll();return;}}}
        else hangUp();
        synchronized(pause){
            wanted=new ArrayList<>(ids);
            if(live==null){live=new Thread(this::live,"Luma house");live.setDaemon(true);live.start();}
        }
    }
    /** The socket stays a moment, for the way back from the next page. */
    void stop(Listener l){listeners.remove(l);if(listeners.isEmpty()){main.removeCallbacks(rest);main.postDelayed(rest,10000);}}
    private void hangUp(){Wire w=wire;wire=null;if(w!=null)w.close();synchronized(pause){pause.notifyAll();}}
    private final Object pause=new Object();
    private void live(){
        int fails=0;List<String> ids;
        while(true){
            synchronized(pause){ids=wanted;if(ids==null||status==Status.REFUSED){live=null;break;}}
            if(status!=Status.ON&&status!=Status.AWAY)setStatus(Status.CONNECTING);
            try(Wire w=new Wire()){
                wire=w;if(wanted!=ids)continue;
                words(w);
                w.tell(say("subscribe_entities").put("entity_ids",new JSONArray(ids)));
                w.socket.setSoTimeout(45000);boolean asked=false;
                while(true){
                    JSONObject m;
                    // Quiet for a while: ask for a sign of life, and give up at the second silence.
                    try{m=w.read();asked=false;}catch(SocketTimeoutException e){if(asked)throw e;asked=true;w.tell(say("ping"));continue;}
                    if("event".equals(m.optString("type"))){hear(m.optJSONObject("event"));fails=0;setStatus(Status.ON);}
                }
            }catch(Refused e){setStatus(Status.REFUSED);continue;}
            catch(IOException|JSONException|RuntimeException e){
                if(wanted==ids){if(++fails>1)setStatus(Status.AWAY);} // one lost connection is taken up again quietly
            }finally{wire=null;}
            if(wanted==ids)synchronized(pause){try{pause.wait(fails<2?1000:Math.min(30000,fails*4000L));}catch(InterruptedException ignored){}}
        }
        if(status!=Status.REFUSED)status=Status.OFF;
    }
    /** subscribe_entities: "a" what there is, "c" what changed, "r" what went. States and attributes come shortened to s and a. */
    private void hear(JSONObject e)throws JSONException{
        if(e==null)return;JSONObject a=e.optJSONObject("a"),c=e.optJSONObject("c");JSONArray r=e.optJSONArray("r");boolean named=false;
        if(a!=null)for(Iterator<String> i=a.keys();i.hasNext();){String id=i.next();JSONObject o=a.getJSONObject(id);JSONObject more=o.optJSONObject("a");named|=take(thing(id),o.optString("s"),more==null?new JSONObject():more);}
        if(c!=null)for(Iterator<String> i=c.keys();i.hasNext();){
            String id=i.next();Thing t=thing(id);JSONObject add=c.getJSONObject(id).optJSONObject("+"),less=c.getJSONObject(id).optJSONObject("-");
            JSONObject more=new JSONObject(t.more.toString());
            if(less!=null){JSONArray gone=less.optJSONArray("a");if(gone!=null)for(int k=0;k<gone.length();k++)more.remove(gone.getString(k));}
            if(add!=null&&add.optJSONObject("a")!=null){JSONObject n=add.getJSONObject("a");for(Iterator<String> k=n.keys();k.hasNext();){String key=k.next();more.put(key,n.get(key));}}
            named|=take(t,add!=null&&add.has("s")?add.optString("s"):t.state,more);
        }
        if(r!=null)for(int i=0;i<r.length();i++)thing(r.getString(i)).state="unavailable";
        if(named)keepNames();changed();
    }
    private static boolean take(Thing t,String state,JSONObject more){
        String name=more.optString("friendly_name",t.id);boolean named=!name.equals(t.name);t.name=name;t.more=more;t.state=state;return named;
    }
    private void keepNames(){List<String> ids=wanted;if(ids==null)return;JSONObject o=new JSONObject();try{for(String id:ids)o.put(id,thing(id).name);}catch(JSONException ignored){}book.edit().putString("names",o.toString()).apply();}
    /** The names of the states ("Open", "Detected") in the launcher's language, from Home Assistant itself. */
    private void words(Wire w)throws IOException,JSONException{
        String code=L.code();if(code.equals(wordsIn)&&!words.isEmpty())return;
        String theirs=code.equals("pt-PT")?"pt":code.equals("zh-CN")?"zh-Hans":code;
        Object r=w.ask(say("frontend/get_translations").put("language",theirs).put("category","entity_component"));
        if(!(r instanceof JSONObject))return;JSONObject all=((JSONObject)r).optJSONObject("resources");if(all==null)return;
        words.clear();
        for(Iterator<String> i=all.keys();i.hasNext();){String k=i.next();if(!k.contains(".state."))continue;String[] p=k.split("\\.");if(p.length==6&&p[2].equals("entity_component")&&p[4].equals("state")&&Arrays.asList(KINDS).contains(kind(p[1]+".")))words.put(p[1]+"."+p[3]+"."+p[5],all.getString(k));}
        wordsIn=code;
    }
    /** What a tile says under the name. */
    String says(Thing t){
        String kind=t.kind();
        if(kind.equals("scene"))return L.t("Scene");if(kind.equals("script"))return t.state.equals("on")?L.t("Running"):t.id.startsWith("script.")?L.t("Script"):L.t("Button");
        if(kind.equals("camera"))return t.gone()?L.t("Not available"):L.t("Camera");
        if(t.gone())return L.t("Not available");
        if(kind.equals("sensor"))return number(t.state,t.more.optString("unit_of_measurement",""));
        if(kind.equals("climate")){
            String now=t.more.isNull("current_temperature")?"":number(t.more.optString("current_temperature"),"°"),aim=t.more.isNull("temperature")||t.state.equals("off")?"":number(t.more.optString("temperature"),"°");
            String mode=word(t);return now.isEmpty()?mode:aim.isEmpty()?now+" · "+mode:now+" → "+aim;}
        String s=word(t);
        if(kind.equals("light")&&t.on()&&t.more.optDouble("brightness",0)>0)return s+" · "+Math.max(1,Math.round(t.more.optDouble("brightness")/2.55))+"%";
        int at=t.more.optInt("current_position",-1);if(kind.equals("cover")&&at>0&&at<100)return s+" · "+at+"%";
        return s;
    }
    private String word(Thing t){
        String domain=t.id.substring(0,t.id.indexOf('.')),s=words.get(domain+"."+(t.type().isEmpty()?"_":t.type())+"."+t.state);if(s==null)s=words.get(domain+"._."+t.state);
        if(s!=null)return s;
        if(t.state.equals("on"))return L.t("On");if(t.state.equals("off"))return L.t("Off");
        s=t.state.replace('_',' ');return s.isEmpty()?s:s.substring(0,1).toUpperCase(Locale.ROOT)+s.substring(1);
    }
    static String number(String raw,String unit){
        String s=raw;
        try{double v=Double.parseDouble(raw);if(!Double.isNaN(v)&&!Double.isInfinite(v)){java.text.NumberFormat f=java.text.NumberFormat.getInstance(Lang.locale());f.setMaximumFractionDigits(Math.abs(v)>=100?0:Math.abs(v)>=10?1:2);s=f.format(v);}}catch(NumberFormatException e){if(s.length()>40)s=s.substring(0,40);}
        if(unit.isEmpty())return s;
        s+=(unit.equals("°")?"":" ")+unit;return L.rtl()?'\u2066'+s+'\u2069':s; // a unit keeps its place in Arabic
    }

    /** What OK does to a thing, or null when it is only shown: a remote is in everyone's hands, so locks and alarms stay as they are. */
    static String[] press(Thing t){
        String domain=t.id.substring(0,t.id.indexOf('.'));
        switch(domain){
            case "light":case "switch":case "input_boolean":case "fan":return new String[]{domain,"toggle"};
            case "scene":case "script":return new String[]{domain,"turn_on"};
            case "button":case "input_button":return new String[]{domain,"press"};
            case "cover":return new String[]{domain,t.state.equals("opening")||t.state.equals("closing")?"stop_cover":t.state.equals("closed")?"open_cover":"close_cover"};
            default:return null;
        }
    }
    void act(Thing t,Runnable failed){
        String[] what=press(t);if(what==null)return;final Wire w=wire;final String id=t.id;
        send.execute(()->{
            try{if(w==null)throw new IOException("away");w.tell(say("call_service").put("domain",what[0]).put("service",what[1]).put("target",new JSONObject().put("entity_id",id)));}
            catch(IOException|JSONException e){main.post(failed);}
        });
    }

    /* ---------- the scene for films, this TV's own ---------- */
    String film(){return book.getString("film","");}
    String filmName(){return book.getString("film_name","");}
    void film(String id,String name){book.edit().putString("film",id).putString("film_name",name).apply();}
    /** Starts a scene or a script without the live view, and tells on the main thread whether Home Assistant took it. */
    void run(String id,java.util.function.Consumer<Boolean> done){
        new Thread(()->{
            boolean ok=false;
            try{
                int code=post(id);if(code==401){synchronized(this){access=null;}code=post(id);}
                ok=code==200;
            }catch(IOException|RuntimeException e){Diag.warn("House","run: "+e.getClass().getSimpleName());}
            final boolean took=ok;main.post(()->done.accept(took));
        },"Luma house run").start();
    }
    private int post(String id)throws IOException{
        HttpURLConnection c=open(url()+"/api/services/"+id.substring(0,id.indexOf('.'))+"/turn_on");
        try{
            c.setReadTimeout(15000); // Home Assistant answers when the scene is done, or after 10 s
            c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Authorization","Bearer "+access());
            try(OutputStream out=c.getOutputStream()){out.write(("{\"entity_id\":\""+id+"\"}").getBytes(StandardCharsets.UTF_8));}
            return c.getResponseCode();
        }finally{c.disconnect();}
    }

    /* ---------- the list in Settings, and pictures ---------- */
    /** Everything the widget can show, by kind and then by room. Blocks. Leaves out what Home Assistant hides, and its
     *  devices' own settings and diagnostics. */
    ArrayList<Entry> list()throws IOException{
        try(Wire w=new Wire()){
            words(w);
            Object states=w.ask(say("get_states"));if(!(states instanceof JSONArray))throw new IOException("no states");
            Map<String,String> rooms=new HashMap<>(),devices=new HashMap<>();Map<String,JSONObject> known=new HashMap<>();JSONObject sorts=new JSONObject();
            Object r=w.ask(say("config/area_registry/list"));if(r instanceof JSONArray)for(int i=0;i<((JSONArray)r).length();i++){JSONObject o=((JSONArray)r).getJSONObject(i);rooms.put(o.optString("area_id"),o.optString("name"));}
            r=w.ask(say("config/device_registry/list"));if(r instanceof JSONArray)for(int i=0;i<((JSONArray)r).length();i++){JSONObject o=((JSONArray)r).getJSONObject(i);if(!o.isNull("area_id"))devices.put(o.optString("id"),o.optString("area_id"));}
            r=w.ask(say("config/entity_registry/list_for_display"));if(r instanceof JSONObject){JSONArray a=((JSONObject)r).optJSONArray("entities");if(a!=null)for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);known.put(o.optString("ei"),o);}}
            List<String> kinds=Arrays.asList(KINDS);ArrayList<Entry> out=new ArrayList<>();
            for(int i=0;i<((JSONArray)states).length();i++){
                JSONObject s=((JSONArray)states).getJSONObject(i);String id=s.optString("entity_id");if(!kinds.contains(kind(id))||id.indexOf(',')>=0)continue;
                JSONObject o=known.get(id);if(o!=null&&(o.optBoolean("hb")||o.has("ec")))continue;
                Thing t=new Thing(id);JSONObject more=s.optJSONObject("attributes");take(t,s.optString("state"),more==null?new JSONObject():more);
                if(t.kind().equals("sensor")&&(t.type().equals("timestamp")||t.type().equals("enum")&&t.gone()))continue;
                String area=o==null?null:o.optString("ai",null);if(area==null&&o!=null)area=devices.get(o.optString("di"));
                String room=area==null?null:rooms.get(area);out.add(new Entry(t,room==null?"":room));
            }
            java.text.Collator abc=java.text.Collator.getInstance(Lang.locale());
            Collections.sort(out,(x,y)->{int k=kinds.indexOf(x.thing.kind())-kinds.indexOf(y.thing.kind());if(k!=0)return k;
                if(x.area.isEmpty()!=y.area.isEmpty())return x.area.isEmpty()?1:-1;k=abc.compare(x.area,y.area);return k!=0?k:abc.compare(x.thing.name,y.thing.name);});
            return out;
        }catch(JSONException e){throw new IOException(e);}
    }
    /** A camera's picture now, about this size, or null. Blocks. */
    Bitmap picture(String id,int width,int height){
        try{
            HttpURLConnection c=open(url()+"/api/camera_proxy/"+id);byte[] data;
            try{c.setRequestProperty("Authorization","Bearer "+access());if(c.getResponseCode()!=200)return null;data=all(c.getInputStream(),12<<20);}finally{c.disconnect();}
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,o);
            int sample=1;while(o.outWidth/(sample*2)>=width&&o.outHeight/(sample*2)>=height)sample*=2;
            o=new BitmapFactory.Options();o.inSampleSize=sample;o.inPreferredConfig=Bitmap.Config.RGB_565;return BitmapFactory.decodeByteArray(data,0,data.length,o);
        }catch(IOException|RuntimeException|OutOfMemoryError e){return null;}
    }
}
