package volna;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;
import org.nyt.simpleVoiceRadio.libs.javazoom.spi.mpeg.sampled.file.MpegAudioFileReader;
import org.nyt.simpleVoiceRadio.libs.javazoom.spi.mpeg.sampled.convert.MpegFormatConversionProvider;
import org.nyt.simpleVoiceRadio.libs.javazoom.spi.vorbis.sampled.file.VorbisAudioFileReader;
import org.nyt.simpleVoiceRadio.libs.jcraft.jorbis.VorbisFile;

final class Wav implements AutoCloseable {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final AudioFormat TARGET=new AudioFormat(48000,16,1,true,false);
    static AudioInputStream vorbis(File file,AudioFormat fmt)throws Exception{
        var read=VorbisFile.class.getDeclaredMethod("read",byte[].class,int.class,int.class,int.class,int.class,int[].class);
        read.setAccessible(true);
        var src=new BufferedInputStream(new FileInputStream(file));
        try{
            var decoder=new VorbisFile(src,null,0);
            return new AudioInputStream(new InputStream(){
                final byte[] buf=new byte[8192];
                final int[] section=new int[1];
                int pos,end;
                public int read(byte[] b,int off,int len)throws IOException{
                    if(len==0)return 0;
                    if(pos>=end){
                        try{end=(int)read.invoke(decoder,buf,buf.length,0,2,1,section);}
                        catch(Exception ex){throw new IOException(ex);}
                        if(end==0)return -1;
                        if(end<0)throw new IOException("Vorbis data error");
                        pos=0;
                    }
                    int n=Math.min(len,end-pos);
                    System.arraycopy(buf,pos,b,off,n);pos+=n;return n;
                }
                public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
                public void close()throws IOException{src.close();}
            },fmt,AudioSystem.NOT_SPECIFIED);
        }catch(Throwable e){src.close();throw e;}
    }
    Path tempDir;
    static File convert(File f)throws Exception{return convert(f,null);}
    static File convert(File f,Path temp)throws Exception{return convert(f,temp,512L*1024*1024);}
    static File convert(File f,Path temp,long maxBytes)throws Exception{
        String name=f.getName().toLowerCase(java.util.Locale.ROOT);
        boolean mp=name.endsWith(".mp3"),og=name.endsWith(".ogg");
        try(AudioInputStream input=mp?new MpegAudioFileReader().getAudioInputStream(f):
                og?new VorbisAudioFileReader().getAudioInputStream(f):AudioSystem.getAudioInputStream(f)){
            AudioFormat fmt=input.getFormat();
            if(maxBytes<512L*1024*1024&&(!Float.isFinite(fmt.getSampleRate())||fmt.getSampleRate()<8000||fmt.getSampleRate()>192000||fmt.getChannels()<1||fmt.getChannels()>8))throw new IOException("Format");
            if(fmt.matches(TARGET)&&!mp&&!og&&maxBytes==512L*1024*1024)return f;
            AudioFormat raw=new AudioFormat(fmt.getSampleRate(),16,fmt.getChannels(),true,false);
            try(AudioInputStream pcm=mp?new MpegFormatConversionProvider().getAudioInputStream(raw,input):
                    og?vorbis(f,raw):AudioSystem.getAudioInputStream(raw,input);
                AudioInputStream converted=AudioSystem.getAudioInputStream(TARGET,new AudioInputStream(new FilterInputStream(pcm){
                    public int read(byte[] b,int off,int len)throws IOException{
                        for(int i=0;i<512;i++){
                            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                            int n=super.read(b,off,len);if(n!=0||len==0)return n;
                        }
                        throw new IOException("Decoder stalled");
                    }
                },raw,AudioSystem.NOT_SPECIFIED))){
                var dir=Files.createDirectories(temp!=null?temp:f.toPath().getParent().resolveSibling("wav-temp"));
                File out=Files.createTempFile(dir,"volna-",".wav").toFile();
                try{
                    try(AudioInputStream bounded=new AudioInputStream(new FilterInputStream(converted){
                        long bytes;
                        public int read(byte[] b,int off,int len)throws IOException{
                            if(Thread.currentThread().isInterrupted()||bytes>maxBytes)throw new IOException("WAV limit");
                            if(bytes/1048576!=(bytes+len)/1048576&&out.getUsableSpace()<128L*1024*1024)throw new IOException("space");
                            int n=super.read(b,off,len);if(n>0&&(bytes+=n)>maxBytes)throw new IOException("WAV limit");return n;
                        }
                    },TARGET,AudioSystem.NOT_SPECIFIED)){
                        if(AudioSystem.write(bounded,AudioFileFormat.Type.WAVE,out)<=44)throw new IOException("Empty audio");
                    }
                    return out;
                }catch(Throwable e){out.delete();throw e;}
            }
        }
    }
    final java.util.Set<String> pending=ConcurrentHashMap.newKeySet();
    final java.util.Map<String,String> failures=new ConcurrentHashMap<>();
    final java.util.Set<String> direct=ConcurrentHashMap.newKeySet();
    final java.util.concurrent.atomic.AtomicBoolean dirty=new java.util.concurrent.atomic.AtomicBoolean();
    final java.util.function.Consumer<String> log;
    volatile String active="";
    Wav(Path cache,java.util.function.Consumer<String> log)throws IOException{
        tempDir=Files.createDirectories(cache);
        this.log=log;
    }
    static String stamp(Path f)throws IOException{
        return f.toAbsolutePath().normalize()+"|"+Files.size(f)+"|"+Files.getLastModifiedTime(f);
    }
    File prepare(Path f)throws IOException{
        String stamp=stamp(f);
        String key=java.util.UUID.nameUUIDFromBytes(stamp.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        Path dest=tempDir.resolve(key+".wav");
        if(direct.contains(key))return f.toFile();
        if(Files.isRegularFile(dest,LinkOption.NOFOLLOW_LINKS)&&Files.size(dest)>44)return dest.toFile();
        if(failures.containsKey(key)||worker.isShutdown()||!pending.add(key))return null;
        worker.submit(()->{
            File ready=null;
            active=f.getFileName().toString();
            try{
                if(!Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)||!stamp.equals(stamp(f)))return;
                if(tempDir.toFile().getUsableSpace()<128L*1024*1024)throw new IOException("space");
                ready=convert(f.toFile(),tempDir);
                if(!stamp.equals(stamp(f)))return;
                if(ready.equals(f.toFile())){
                    try(var a=AudioSystem.getAudioInputStream(ready)){if(a.getFrameLength()<=0)throw new IOException("empty");}
                    direct.add(key);
                }else Files.move(ready.toPath(),dest,StandardCopyOption.REPLACE_EXISTING);
                dirty.set(true);
            }catch(Exception|LinkageError e){
                if(!worker.isShutdown()){
                    String why=active+" • "+("space".equals(e.getMessage())?"мало места":e.getClass().getSimpleName());
                    failures.put(key,why);
                    log.accept("Ошибка WAV: "+why);
                }
            }finally{
                if(ready!=null&&!ready.equals(f.toFile()))ready.delete();
                active="";
                pending.remove(key);
            }
        });
        return null;
    }
    String status(){return "В очереди WAV: "+pending.size()+" • ошибок: "+failures.size()+(active.isEmpty()?"":" • "+active);}
    public void close(){worker.shutdownNow();}
}
