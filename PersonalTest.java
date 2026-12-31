package volna;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.source.ServerDirectSource;
import su.plo.voice.api.server.player.*;
import su.plo.voice.api.audio.codec.AudioEncoder;
import su.plo.voice.api.encryption.Encryption;
import static volna.PocketTest.mock;
class PersonalTest {
 static HttpClient http=HttpClient.newHttpClient();
 static String base;
 static String post(String key,String path,Object value,int expected)throws Exception{
    var body=value instanceof Path p?HttpRequest.BodyPublishers.ofFile(p):HttpRequest.BodyPublishers.ofString((String)value);
    var resp=http.send(HttpRequest.newBuilder(URI.create(base+path)).header("X-Session",key).POST(body).build(),HttpResponse.BodyHandlers.ofByteArray());
    if(resp.statusCode()!=expected)throw new AssertionError(path+" "+resp.statusCode()+" "+new String(resp.body(),0,Math.min(120,resp.body().length)));
    return new String(resp.body(),java.nio.charset.StandardCharsets.UTF_8);
 }
 static void audio(Station s,UUID a,UUID b)throws Exception{
    var out=new PocketAudio(s);
    var listenerA=mock(VoiceServerPlayer.class,(n,v)->true);
    var listenerB=mock(VoiceServerPlayer.class,(n,v)->true);
    var pm=mock(VoiceServerPlayerManager.class,(n,v)->Optional.of(v[0].equals(a)?listenerA:listenerB));
    AtomicInteger ca=new AtomicInteger(),cb=new AtomicInteger(),bad=new AtomicInteger();
    var line=mock(ServerSourceLine.class,(n,v)->{
        Object person=v[0];
        return mock(ServerDirectSource.class,(name,args)->{
            if(name.equals("getPlayer"))return person;
            if(name.equals("sendAudioFrame")){
                var packet=(byte[])args[0];
                if((packet[0]==0)!=(person==listenerA))bad.incrementAndGet();
                (person==listenerA?ca:cb).incrementAndGet();
            }
            return true;
        });
    });
    var encoder=mock(AudioEncoder.class,(n,v)->switch(n){
        case "encode"->{boolean audible=false;for(short sample:(short[])v[0])if(sample!=0)audible=true;yield new byte[]{(byte)(audible?1:0)};}
        case "isOpen"->true;
        default->null;
    });
    var encryption=mock(Encryption.class,(n,v)->v[0]);
    var pv=mock(PlasmoVoiceServer.class,(n,v)->switch(n){
        case "getPlayerManager"->pm;
        case "createOpusEncoder"->encoder;
        case "getDefaultEncryption"->encryption;
        default->null;
    });
    var la=s.personal.players.get(a);var lb=s.personal.players.get(b);
    la.command("volume","0");
    try{
        for(var name:List.of("voice","line")){
            var f=PocketAudio.class.getDeclaredField(name);f.setAccessible(true);f.set(out,name.equals("voice")?pv:line);
        }
        out.listeners(Set.of(a,b));
        out.start(lb.playing.url(false));Thread.sleep(530);
        assert ca.get()>6&&cb.get()>6&&bad.get()==0:ca+" / "+cb+" bad "+bad;
        la.command("pause","");out.listeners(Set.of(a,b));
        int na=ca.get(),nb=cb.get();Thread.sleep(250);
        assert na==ca.get()&&cb.get()>nb;
        out.stop();out.listeners(Set.of(b));nb=cb.get();Thread.sleep(180);
        assert cb.get()>nb;
        var pos=la.playing.position;
        la.command("resume","");out.listeners(Set.of(a,b));Thread.sleep(200);
        assert la.playing.position>pos;
        out.listeners(Set.of());Thread.sleep(70);
        pos=la.playing.position;Thread.sleep(120);assert la.playing.position==pos;
        System.out.println("Private streams PASS "+ca+" / "+cb);
    }finally{out.shutdown();}
 }
 public static void main(String[] args)throws Exception{
    Path root=Files.createTempDirectory("volna-personal").resolve("audio");
    var a=UUID.randomUUID();var b=UUID.randomUUID();
    Station s=new Station(root,2,2);
    s.personal=new Personal(s,2,1,15);s.listen(new InetSocketAddress("127.0.0.1",0));
    base="http://127.0.0.1:"+s.server.getAddress().getPort();
    String ka=s.login(a,"Alice",15),kb=s.login(b,"Bob",15);
    double saved;
    try{
        assert post(ka,"/mine/state","",200).contains("false");
        post(ka,"/mine/create","",200);post(kb,"/mine/create","",200);
        post(ka,"/mine/upload/Test.mp3",Path.of(args[0]),200);
        byte[] tone=Files.readAllBytes(Path.of(args[1]));
        for(int i=44;i<tone.length-1;i+=2){tone[i]=(byte)(i%100);tone[i+1]=12;}
        Path fixture=root.resolveSibling("tone.wav");Files.write(fixture,tone);
        post(kb,"/mine/upload/Test.wav",fixture,200);
        post(kb,"/mine/upload/second.wav",fixture,200);
        post(kb,"/mine/upload/excess.wav",fixture,409);
        post(ka,"/mine/upload/fake.mp3","broken",422);
        post(ka,"/mine/upload/..%2Ffile.wav","a",409);
        var la=s.personal.players.get(a);var lb=s.personal.players.get(b);
        var one=la.d.tracks.keySet().iterator().next();var two=lb.d.tracks.keySet().iterator().next();
        assert !la.dir.equals(lb.dir)&&Files.isRegularFile(la.file(one));
        assert !post(kb,"/mine/state","",200).contains(one);
        post(kb,"/mine/play",one,409);post(kb,"/mine/delete",one,409);
        post(ka,"/mine/newlist","Winter",200);post(ka,"/mine/add",one,200);
        post(ka,"/mine/play",one,200);post(kb,"/mine/play",two,200);
        post(ka,"/mine/seek",la.playing.id+":1",200);
        audio(s,a,b);
        saved=la.playing.position;
        s.scan();assert s.tracks.isEmpty();
        post(kb,"/review/catalog","",403);
        post(kb,"/review/approve",a+"/"+one,403);
        s.operator=b::equals;s.drain(()->{});
        post(kb,"/review/preview",a+"/"+one,409);
        post(ka,"/mine/offer",one,200);
        assert post(kb,"/review/preview",a+"/"+one,200).startsWith("RIFF");
        post(kb,"/review/approve",a+"/"+one,200);
        post(kb,"/review/approve",a+"/"+one,409);
        s.scan();assert s.tracks.size()==1;
        post(kb,"/mine/offer",two,200);post(kb,"/review/reject",b+"/"+two,200);
        post(kb,"/review/delete",b+"/"+two,200);assert !Files.exists(lb.file(two));
    }finally{s.close();http.close();}
    var after=new Station(root,2,2);
    after.personal=new Personal(after,2,1,15);
    try{
        var l=after.personal.players.get(a);
        assert l.d.list.equals("Winter")&&l.items().size()==1;
        assert l.playing.position==saved:l.playing.position+" vs "+saved;
        assert l.get(l.d.selected).status().equals("approved");
        l.remove(l.d.selected);after.scan();assert after.tracks.size()==1;
        System.out.println("Personal storage, HTTP, moderation, restart PASS");
    }finally{after.close();}
 }
}

