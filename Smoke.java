package volna;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
public class Smoke {
    static HttpClient client=HttpClient.newHttpClient();
    static String base,key="";
    static String call(String path,String q,int expected)throws Exception{
        var req=HttpRequest.newBuilder(URI.create(base+path)).header("X-Session",key);
        if(q!=null)req.POST(HttpRequest.BodyPublishers.ofString(q));
        var response=client.send(req.build(),HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=expected)throw new AssertionError(path+" "+response);
        return response.body();
    }
    public static void main(String[] args)throws Exception{
        var root=Files.createTempDirectory(Path.of("."),"test");
        for(int i=1;i<=3;i++)Files.createFile(root.resolve(i+" - Автор - Тест "+i+".wav"));
        var s=new Station(root,3,2);
        try{
            s.scan();s.listen(new InetSocketAddress("127.0.0.1",0));
            assert Endpoint.parse("0.0.0.0","25680","example.org:25680/").url().equals("http://example.org:25680");
            for(String value:List.of("http://0.0.0.0:123","http://example.org:99999","http://bad address")){
                try{Endpoint.parse("127.0.0.1","8080",value);throw new AssertionError();}
                catch(IllegalArgumentException expected){}
            }
            var other=new Station(root,3,2);
            try{other.listen(s.server.getAddress());throw new AssertionError();}
            catch(java.net.BindException expected){}finally{other.close();}
            base="http://127.0.0.1:"+s.server.getAddress().getPort();
            assert call("/",null,200).contains("Волна");
            call("/state",null,401);
            UUID id=UUID.randomUUID();
            key=s.login(id,"Player",1);
            assert call("/local","автор",200).contains("Тест 1");
            call("/order","../x",409);
            call("/order","1",200);call("/order","1",409);
            call("/order","2",200);call("/order","3",409);
            s.tick(true,f->false);assert s.queue.size()==2;
            s.tick(false,f->true);assert s.current.song().id().equals("1");
            assert call("/state",null,200).contains("Тест 2");
            s.tick(false,f->true);assert s.current.song().id().equals("2");
            s.tick(false,f->true);assert s.current==null;
            call("/admin/skip","",403);
            call("/admin/theme","summer",403);
            assert !call("/state",null,200).contains("themeMode");
            call("/logs",null,403);
            var shared=Files.createTempDirectory(Path.of("."),"shared");
            s.shared=shared;
            Path nested=Files.createDirectories(shared.resolve("album"));
            var media=Files.createFile(nested.resolve("Артист - Метель.mp3"));
            s.scan();
            Files.createFile(shared.resolve("777777.wav"));
            Files.createFile(nested.resolve("Туман.mp3"));s.scan();
            assert s.tracks.containsKey("777777");
            Files.createFile(shared.resolve("555 - Артист - Метель.wav"));s.scan();
            assert s.tracks.containsKey("555");
            s.operator=who->who.equals(id);
            s.drain(()->{});
            var ticks=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
            ticks.scheduleAtFixedRate(()->s.drain(()->{}),0,20,java.util.concurrent.TimeUnit.MILLISECONDS);
            try{
                call("/admin/theme","invalid",400);
                call("/admin/theme","summer",200);
                assert call("/state",null,200).contains("\"theme\":\"summer\"");
                var restarted=new Station(root,3,2);
                try{assert restarted.theme.equals("summer");}finally{restarted.close();}
                call("/admin/theme","auto",200);
                assert Station.seasonal(java.time.LocalDate.of(2027,10,31)).equals("halloween");
                call("/admin/list","987654",409);
                String report=call("/logs",null,200);
                assert report.contains("найдено 0")&&!report.contains(key);
                call("/admin/list","2,3",200);
                call("/order","1",200);
                s.tick(false,f->true);assert s.current.song().id().equals("1");
                s.tick(false,f->true);assert s.current.song().id().equals("2");
                call("/admin/stop","",200);s.tick(false,f->true);assert s.current==null;
                call("/admin/resume","",200);s.tick(false,f->true);assert s.current.song().id().equals("3");
                call("/admin/close","",200);call("/order","1",409);
                call("/admin/play","1",200);s.tick(false,f->true);assert s.current.song().id().equals("1");
                call("/admin/mix","",200);
                call("/admin/off","",200);
                s.installRadio();s.installRadio();s.scan();
                assert com.google.gson.JsonParser.parseString(call("/fm","",200)).getAsJsonArray().size()==3;
                call("/admin/fm","",200);
                assert s.rotation.size()==3;
                s.tick(false,f->true);assert s.current.song().id().startsWith("fm-");
            }finally{ticks.shutdownNow();ticks.awaitTermination(1,java.util.concurrent.TimeUnit.SECONDS);}
            s.operator=who->false;
            s.drain(()->{});call("/logs",null,403);call("/admin/play","1",403);call("/admin/theme","love",403);
            s.login(id,"Player",1);call("/state",null,401);
            System.out.println("PASS");
        }finally{s.close();client.close();}
    }
}
