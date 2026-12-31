package volna;
import dev.nybikyt.simpleVoiceRadio.Audio.AudioStreamer;
import dev.nybikyt.simpleVoiceRadio.Voice.VoiceBackend;
import javax.sound.sampled.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class TransportTest {
 public static void main(String[] args)throws Exception{
    Transport t=new Transport(new File(args[0]));
    var pair=new Transport(t.file);
    try(var main=AudioSystem.getAudioInputStream(pair.url(true));var pocket=AudioSystem.getAudioInputStream(pair.url(false))){
        assert pair.change("seek",pair.id+":2").isEmpty();
        assert pair.change("speed",pair.id+":1.25").isEmpty();
        byte[] chunk=main.readNBytes(1920);
        assert chunk.length==1920&&Arrays.equals(chunk,pocket.readNBytes(1920));
        assert pair.change("pause",pair.id+":").isEmpty();
        assert Arrays.equals(main.readNBytes(1920),new byte[1920]);
        assert Arrays.equals(pocket.readNBytes(1920),new byte[1920]);
    }
    var st=new Station(Files.createTempDirectory("air"),2,2);
    var uid=UUID.randomUUID();
    var key=st.login(uid,"OP",2);
    st.current=new Station.Order(new Station.Song("1","sound","test",true),"OP",uid);
    st.transport=t;
    var action=new Station.Action(key,"pause",t.id+":",List.of(),new CompletableFuture<>());
    st.operator=u->false;
    assert !st.apply(action,()->{}).isEmpty();
    st.operator=u->true;
    AtomicInteger frames=new AtomicInteger();
    VoiceBackend.Encoder encoder=new VoiceBackend.Encoder(){
      public byte[] encode(short[] pcm){frames.incrementAndGet();return new byte[10];}
      public void close(){}
    };
    var future=AudioStreamer.streamAudio(()->AudioSystem.getAudioInputStream(t.url(true)),encoder,b->{},null,false,false);
    try{
      for(int i=0;i<100&&frames.get()<6&&!future.isDone();i++)Thread.sleep(20);
      if(future.isDone())future.get();
      assert frames.get()>=6:frames;
      assert st.apply(action,()->{}).isEmpty();
      Thread.sleep(100);
      double p=t.position;
      Thread.sleep(160);assert t.position==p;
      assert !t.change("seek","old:1").isEmpty();
      assert !t.change("seek",t.id+":NaN").isEmpty();
      assert !t.change("speed",t.id+":30").isEmpty();
      assert t.change("seek",t.id+":4").isEmpty();
      assert t.change("jump",t.id+":-2").isEmpty();
      assert t.position==96000;
      assert t.change("speed",t.id+":2").isEmpty();
      assert t.change("unpause",t.id+":").isEmpty();
      Thread.sleep(420);
      double delta=t.position/48000-2;
      assert delta>0.55&&delta<1.2:delta;
      assert t.change("seek",t.id+":7.5").isEmpty();
      future.get(3,TimeUnit.SECONDS);
      assert t.position==t.length;
      System.out.println("Transport PASS "+frames+" frames, speed 2x: "+delta);
    }finally{AudioStreamer.stopStreaming();st.close();}
 }
}
