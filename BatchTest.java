package volna;
import java.nio.file.*;
import java.util.*;
import java.net.*;
import java.net.http.*;
import javax.sound.sampled.*;
class BatchTest{
 public static void main(String[] args)throws Exception{
 Path root=Files.createTempDirectory(Path.of("."),"batch").resolve("audio");
 var cache=root.resolveSibling("wav-cache");
 var s=new Station(root,2,2);s.wav=new Wav(cache,s::log);
 try(var client=HttpClient.newHttpClient()){
 s.listen(new InetSocketAddress("127.0.0.1",0));
 var id=UUID.randomUUID();var key=s.login(id,"Test",5);
 for(String arg:args){
  Path p=Path.of(arg);
  var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+s.server.getAddress().getPort()+"/import/"+p.getFileName())).header("X-Session",key).POST(HttpRequest.BodyPublishers.ofFile(p)).build();
  if(s.admins.isEmpty()){
    assert client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode()==403;
    s.operator=u->true;s.drain(()->{});
  }
  assert client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode()==200;
  assert client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode()==409;
 }
 Files.writeString(root.resolve("bad.wav"),"broken");
 s.scan();
 for(int i=0;i<1000&&!s.wav.pending.isEmpty();i++)Thread.sleep(20);
 s.scan();
 System.out.println(s.report());
 assert s.tracks.size()==args.length && s.wav.failures.size()==1;
 var prev=new HashMap<>(s.files);
 s.wav.close();s.wav=new Wav(cache,s::log);
 s.scan();
 for(int i=0;i<1000&&!s.wav.pending.isEmpty();i++)Thread.sleep(20);
 s.scan();assert s.files.equals(prev);
 s.program.addAll(s.tracks.keySet());
 for(int i=0;i<args.length;i++){
 s.tick(false,f->{try(var a=AudioSystem.getAudioInputStream(f)){
 assert a.getFormat().matches(Wav.TARGET)&&a.getFrameLength()>0;return true;}catch(Exception e){throw new AssertionError(e);}});
 assert s.current!=null;
 }
 System.out.println("Batch PASS");
 }finally{s.close();}
 }
}
