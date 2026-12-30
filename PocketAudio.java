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

@Addon(id="volna-pocket",name="Volna Pocket",scope=AddonLoaderScope.SERVER,version="2.0.1",authors={"Volna"})
public final class PocketAudio implements AddonInitializer {
    @InjectPlasmoVoice private PlasmoVoiceServer voice;
    private volatile ServerSourceLine line;
    private final Map<UUID,ServerDirectSource> outputs=new HashMap<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("Volna-pocket").factory());
    private final Station log;
    private Future<?> job;
    private long sequence;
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
                it.remove();dispose(e.getValue());
            }
        }
        for(UUID id:wanted)if(!outputs.containsKey(id))
            voice.getPlayerManager().getPlayerById(id).filter(p->p.hasVoiceChat()).ifPresent(p->outputs.put(id,line.createDirectSource(p,false)));
    }
    private void dispose(ServerDirectSource out){
        try{out.sendAudioEnd(++sequence);}catch(Exception ignored){}
        try{out.remove();}catch(Exception ignored){}
    }
    synchronized void stop(){
        generation++;
        if(job!=null){job.cancel(true);job=null;}
        for(var out:outputs.values())try{out.sendAudioEnd(++sequence);}catch(Exception ignored){}
    }
    synchronized void shutdown(){
        stop();line=null;
        outputs.values().forEach(this::dispose);outputs.clear();worker.shutdownNow();
    }
    synchronized void start(File file){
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
    private void pump(File f,long token,long begin){
        byte[] buf=new byte[1920]; short[] pcm=new short[960];
        try(var in=AudioSystem.getAudioInputStream(f);var enc=voice.createOpusEncoder(false)){
            if(!in.getFormat().matches(Wav.TARGET))throw new IOException("Ожидался PCM 48 кГц");
            if(!enc.isOpen())enc.open();
            for(long due=begin;token==generation&&frame(in,buf,pcm);due+=20000000L){
                long delay=due-System.nanoTime();
                if(delay>0)TimeUnit.NANOSECONDS.sleep(delay);
                if(delay< -100000000L)continue;
                synchronized(this){if(token!=generation)return;if(outputs.isEmpty())continue;}
                byte[] packet=voice.getDefaultEncryption().encrypt(enc.encode(pcm));
                synchronized(this){
                    if(token!=generation)return;
                    long seq=++sequence;
                    var it=outputs.values().iterator();
                    while(it.hasNext()){
                        var out=it.next();
                        try{out.sendAudioFrame(packet,seq);}
                        catch(Exception ex){it.remove();dispose(out);}
                    }
                }
            }
        }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        catch(Exception|LinkageError ex){if(token==generation)log.log("Карманное радио • "+ex);}
        finally{synchronized(this){if(token==generation)for(var out:outputs.values())try{out.sendAudioEnd(++sequence);}catch(Exception ignored){}}}
    }
}
