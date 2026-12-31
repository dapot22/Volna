package volna;
import java.lang.reflect.Proxy;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.*;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.source.ServerDirectSource;
import su.plo.voice.api.server.player.*;
import su.plo.voice.api.audio.codec.AudioEncoder;
import su.plo.voice.api.encryption.Encryption;
class PocketTest{
    interface Handler{Object run(String name,Object[] a);}
    static <T>T mock(Class<T> type,Handler h){
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(p,m,a)->h.run(m.getName(),a)));
    }
    public static void main(String[] args)throws Exception{
        var station=new Station(java.nio.file.Files.createTempDirectory("pocket"),2,2);
        var audio=new PocketAudio(station);
        var count=new AtomicInteger();
        var player=mock(VoiceServerPlayer.class,(n,a)->true);
        var pm=mock(VoiceServerPlayerManager.class,(n,a)->Optional.of(player));
        var direct=mock(ServerDirectSource.class,(n,a)->{
            if(n.equals("getPlayer"))return player;
            if(n.equals("sendAudioFrame"))count.incrementAndGet();
            return true;
        });
        var line=mock(ServerSourceLine.class,(n,a)->direct);
        var encoder=mock(AudioEncoder.class,(n,a)->switch(n){
            case "encode"->{assert ((short[])a[0]).length==960;yield new byte[10];}
            case "isOpen"->true;
            default->null;
        });
        var encryption=mock(Encryption.class,(n,a)->a[0]);
        var pv=mock(PlasmoVoiceServer.class,(n,a)->switch(n){
            case "getPlayerManager"->pm;
            case "createOpusEncoder"->encoder;
            case "getDefaultEncryption"->encryption;
            default->null;
        });
        try{
            for(var name:List.of("voice","line")){
                var f=PocketAudio.class.getDeclaredField(name);f.setAccessible(true);f.set(audio,name.equals("voice")?pv:line);
            }
            UUID id=UUID.randomUUID();
            audio.start(new Transport(new File(args[0])).url(true));
            Thread.sleep(150);assert count.get()==0;
            audio.listeners(Set.of(id));Thread.sleep(350);
            assert count.get()>2:station.report();
            audio.listeners(Set.of());int old=count.get();Thread.sleep(150);assert count.get()==old;
            audio.listeners(Set.of(id));Thread.sleep(200);assert count.get()>old;
            audio.stop();old=count.get();Thread.sleep(150);assert count.get()==old;
            System.out.println("Pocket PASS "+old);
        }finally{audio.shutdown();station.close();}
    }
}
