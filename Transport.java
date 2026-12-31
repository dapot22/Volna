package volna;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.UUID;
import javax.sound.sampled.*;

/** Shared transport for the stationary radio and personal receivers. No network I/O. */
final class Transport {
    final String id=UUID.randomUUID().toString();
    final File file;
    volatile long length;
    volatile double position;
    record Settings(long version,long frame,double speed,boolean paused){}
    volatile Settings settings=new Settings(0,0,1,false);
    Transport(File file){this.file=file;}
    synchronized String change(String cmd,String arg){
        int sep=arg.indexOf(':');
        if(sep<0||!id.equals(arg.substring(0,sep))||length<=0)return "Эфир изменился. Обновите страницу.";
        String value=arg.substring(sep+1);
        var s=settings;
        try{
            switch(cmd){
                case "pause","unpause" -> settings=new Settings(s.version,s.frame,s.speed,cmd.equals("pause"));
                case "speed" -> {
                    if(!java.util.Set.of("0.5","0.75","1","1.25","1.5","1.75","2").contains(value))return "Недоступная скорость";
                    settings=new Settings(s.version,s.frame,Double.parseDouble(value),s.paused);
                }
                case "seek","jump" -> {
                    double seconds=Double.parseDouble(value);
                    if(!Double.isFinite(seconds)||Math.abs(seconds)>86400)return "Неверная позиция";
                    long target=Math.round((cmd.equals("jump")?position:0)+seconds*48000);
                    target=Math.clamp(target,0L,Math.max(0L,length-960));
                    position=target;
                    settings=new Settings(s.version+1,target,s.speed,s.paused);
                }
                default -> {return "Неизвестная команда";}
            }
        }catch(NumberFormatException e){return "Неверная позиция";}
        return "";
    }
    URL url(boolean primary){
        try{
            return URL.of(URI.create("volna:/"+id+".wav"),new URLStreamHandler(){
                protected URLConnection openConnection(URL u){
                    return new URLConnection(u){
                        public void connect(){connected=true;}
                        public InputStream getInputStream()throws IOException{
                            return new SequenceInputStream(new ByteArrayInputStream(header()),new Reader(primary));
                        }
                    };
                }
            });
        }catch(MalformedURLException e){throw new IllegalStateException(e);}
    }
    // The true output length changes on pause or seek. EOF comes from Reader.
    static byte[] header(){
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46464952).putInt(0x7ffffff0).putInt(0x45564157).putInt(0x20746d66)
            .putInt(16).putShort((short)1).putShort((short)1).putInt(48000).putInt(96000)
            .putShort((short)2).putShort((short)16).putInt(0x61746164).putInt(0x7fffffcc).array();
    }
    final class Reader extends InputStream{
        final boolean primary;
        final byte[] cache=new byte[16384];
        final RandomAccessFile src;
        long offset,base=-1,version=-1;
        int valid;
        double cursor;
        int pending=-1;
        Reader(boolean primary)throws IOException{
            this.primary=primary;
            src=new RandomAccessFile(file,"r");
            try{
                if(src.readInt()!=0x52494646)throw new IOException("RIFF");
                src.skipBytes(4);
                if(src.readInt()!=0x57415645)throw new IOException("WAVE");
                for(;;){
                    int tag=src.readInt();
                    long bytes=Integer.toUnsignedLong(Integer.reverseBytes(src.readInt()));
                    if(tag==0x64617461){
                        offset=src.getFilePointer();
                        long frames=Math.min(bytes,src.length()-offset)/2;
                        if(frames<=0)throw new IOException("Empty WAV");
                        length=frames;break;
                    }
                    src.seek(src.getFilePointer()+bytes+(bytes&1));
                }
            }catch(IOException e){src.close();throw e;}
        }
        int sample(long i)throws IOException{
            if(i<base||i>=base+valid){
                base=i;src.seek(offset+2*i);
                valid=(int)Math.min(cache.length/2,length-i);
                src.readFully(cache,0,valid*2);
            }
            int j=(int)(i-base)*2;
            return (cache[j]&255)|(cache[j+1]<<8);
        }
        public int read(byte[] b,int off,int len)throws IOException{
            java.util.Objects.checkFromIndexSize(off,len,b.length);
            int end=off+Math.min(len,1920),p=off;
            if(len==0)return 0;
            if(pending>=0){b[p++]=(byte)pending;pending=-1;}
            Settings s=settings;
            if(version!=s.version){cursor=primary&&version<0?position:s.frame;version=s.version;}
            if(!primary&&Math.abs(cursor-position)>4800)cursor=position;
            while(p<end&&cursor<length){
                int v=0;
                if(!s.paused){
                    long i=(long)cursor;
                    int a=sample(i);
                    v=cursor==i?a:(int)Math.round(a+(sample(Math.min(i+1,length-1))-a)*(cursor-i));
                    cursor+=s.speed;
                }
                b[p++]=(byte)v;
                if(p<end)b[p++]=(byte)(v>>8);else pending=(v>>8)&255;
            }
            if(primary)synchronized(Transport.this){if(settings.version==version)position=Math.min(cursor,length);}
            return p==off?-1:p-off;
        }
        public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
        public void close()throws IOException{src.close();}
    }
}

