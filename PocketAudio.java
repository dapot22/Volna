package volna;
import su.plo.voice.api.addon.*;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.source.ServerDirectSource;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;

@Addon(id="volna-pocket",name="Volna Pocket",scope=AddonLoaderScope.SERVER,version="3.2.0",authors={"Volna"})
public final class PocketAudio implements AddonInitializer {
    @InjectPlasmoVoice private PlasmoVoiceServer voice;
    private volatile ServerSourceLine line;
    private final Map<UUID,ServerDirectSource> outputs=new HashMap<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("Volna-pocket").factory());
    private final Station log;
    private Future<?> job;
    private final Map<ServerDirectSource,Long> sequence=new IdentityHashMap<>();
    private long nextSequence(ServerDirectSource out){return sequence.merge(out,1L,Long::sum);}
    private volatile long generation;
    PocketAudio(Station log){this.log=log;}
    public void onAddonInitialize(){
        line=voice.getSourceLineManager().createBuilder(this,"volna_pocket","Карманное радио","plasmovoice:textures/icons/speaker.png",20).build();
        log.log("Карманное радио • Plasmo Voice подключён");
    }
    public void onAddonShutdown(){shutdown();}
    synchronized void listeners(Set<UUID> wanted){
        if(line==null)return;
        var it=outputs.entrySet().iterator();
        while(it.hasNext()){
            var e=it.next();
            if(!wanted.contains(e.getKey())||!e.getValue().getPlayer().hasVoiceChat()){
                var job=jobs.remove(e.getKey());if(job!=null)job.task.cancel(true);
                it.remove();dispose(e.getValue());
            }
        }
        for(UUID id:wanted)if(!outputs.containsKey(id))
            voice.getPlayerManager().getPlayerById(id).filter(p->p.hasVoiceChat()).ifPresent(p->outputs.put(id,line.createDirectSource(p,false)));
        updatePersonal();
    }
    private final Map<UUID,Personal.Library> personal=new HashMap<>();
    private final Map<UUID,Session> jobs=new HashMap<>();
    private final ExecutorService streams=Executors.newThreadPerTaskExecutor(Thread.ofPlatform().daemon().name("Volna-private-",0).factory());
    private static class Session{
        final Transport track;
        Future<?> task;
        Session(Transport track){this.track=track;}
    }
    private final Set<UUID> connectedLast=new HashSet<>();
    private void updatePersonal(){
        if(log.personal==null)return;
        for(UUID id:connectedLast)if(!outputs.containsKey(id)){
            var l=log.personal.players.get(id);if(l!=null)l.connected=false;
        }
        connectedLast.clear();connectedLast.addAll(outputs.keySet());
        Set<UUID> all=new HashSet<>(outputs.keySet());all.addAll(personal.keySet());
        for(UUID id:all){
            var out=outputs.get(id);
            var lib=log.personal.players.get(id);
            if(lib!=null)lib.connected=out!=null;
            boolean privateMode=out!=null&&lib!=null&&lib.isPersonal();
            Transport tr=privateMode?lib.active():null;
            var old=jobs.get(id);
            if(old!=null&&(tr!=old.track||old.task.isDone())){
                jobs.remove(id);old.task.cancel(true);
                if(out!=null)try{out.sendAudioEnd(nextSequence(out));}catch(Exception ignored){}
            }
            if(!privateMode){personal.remove(id);continue;}
            if(personal.put(id,lib)==null)try{out.sendAudioEnd(nextSequence(out));}catch(Exception ignored){}
            if(tr!=null&&!jobs.containsKey(id)){
                var session=new Session(tr);jobs.put(id,session);
                session.task=streams.submit(()->playPrivate(lib,session,out));
            }
        }
    }
    private void playPrivate(Personal.Library lib,Session session,ServerDirectSource out){
        var tr=session.track;
        byte[] buf=new byte[1920];short[] pcm=new short[960];
        boolean failed=false;
        try(var in=AudioSystem.getAudioInputStream(tr.url(true));var encoder=voice.createOpusEncoder(false)){
            if(!encoder.isOpen())encoder.open();
            for(long due=System.nanoTime();;due+=20000000L){
                long delay=due-System.nanoTime();
                if(delay>0)TimeUnit.NANOSECONDS.sleep(delay);
                if(delay< -100000000L)due=System.nanoTime();
                if(Thread.currentThread().isInterrupted()||lib.active()!=tr)return;
                if(!frame(in,buf,pcm))break;
                int volume=lib.volume();
                if(volume!=100)for(int i=0;i<pcm.length;i++)pcm[i]=(short)(pcm[i]*volume/100);
                byte[] packet=voice.getDefaultEncryption().encrypt(encoder.encode(pcm));
                synchronized(this){
                    if(jobs.get(lib.id)!=session||outputs.get(lib.id)!=out||lib.active()!=tr)return;
                    out.sendAudioFrame(packet,nextSequence(out));
                }
            }
        }catch(InterruptedException ex){return;}
        catch(Exception|LinkageError ex){failed=true;}
        synchronized(this){if(jobs.get(lib.id)==session)lib.finished(tr,failed);}
    }
    private void endShared(){
        outputs.forEach((id,out)->{if(!personal.containsKey(id))try{out.sendAudioEnd(nextSequence(out));}catch(Exception ignored){}});
    }


    private void dispose(ServerDirectSource out){
        try{out.sendAudioEnd(nextSequence(out));}catch(Exception ignored){}
        sequence.remove(out);try{out.remove();}catch(Exception ignored){}
    }
    synchronized void stop(){
        generation++;
        if(job!=null){job.cancel(true);job=null;}
        endShared();
    }
    synchronized void shutdown(){
        stop();line=null;streams.shutdownNow();jobs.clear();personal.clear();
        outputs.values().forEach(this::dispose);outputs.clear();worker.shutdownNow();
    }
    synchronized void start(java.net.URL file){
        stop();
        long token=generation,begin=System.nanoTime();
        if(line!=null)job=worker.submit(()->pump(file,token,begin));
    }
    static boolean frame(AudioInputStream in,byte[] buf,short[] pcm)throws IOException{
        int n=in.readNBytes(buf,0,buf.length);
        if(n==0)return false;
        for(int i=0;i<pcm.length;i++)pcm[i]=2*i+1<n?(short)((buf[2*i]&255)|(buf[2*i+1]<<8)):0;
        return true;
    }
    private void pump(java.net.URL f,long token,long begin){
        byte[] buf=new byte[1920]; short[] pcm=new short[960];
        try(var in=AudioSystem.getAudioInputStream(f);var enc=voice.createOpusEncoder(false)){
            if(!in.getFormat().matches(Wav.TARGET))throw new IOException("Ожидался PCM 48 кГц");
            if(!enc.isOpen())enc.open();
            for(long due=begin;token==generation&&frame(in,buf,pcm);due+=20000000L){
                long delay=due-System.nanoTime();
                if(delay>0)TimeUnit.NANOSECONDS.sleep(delay);
                if(delay< -100000000L)continue;
                synchronized(this){if(token!=generation)return;if(outputs.isEmpty()||personal.keySet().containsAll(outputs.keySet()))continue;}
                byte[] packet=voice.getDefaultEncryption().encrypt(enc.encode(pcm));
                synchronized(this){
                    if(token!=generation)return;
                    
                    var it=outputs.entrySet().iterator();
                    while(it.hasNext()){
                        var e=it.next();if(personal.containsKey(e.getKey()))continue;var out=e.getValue();
                        try{out.sendAudioFrame(packet,nextSequence(out));}
                        catch(Exception ex){it.remove();dispose(out);}
                    }
                }
            }
        }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        catch(Exception|LinkageError ex){if(token==generation)log.log("Карманное радио • "+ex);}
        finally{synchronized(this){if(token==generation)endShared();}}
    }
}
