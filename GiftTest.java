package volna;
import java.nio.file.*;
import java.util.*;
import java.net.*;
import static volna.PersonalTest.*;
class GiftTest{
    static Station open(Path root,int quota)throws Exception{
        var s=new Station(root,2,2);
        s.personal=new Personal(s,quota,2,15);
        s.listen(new InetSocketAddress("127.0.0.1",0));
        base="http://127.0.0.1:"+s.server.getAddress().getPort();
        return s;
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("volna-gifts").resolve("audio");
        UUID alice=UUID.randomUUID(),bob=UUID.randomUUID(),eve=UUID.randomUUID();
        var s=open(root,2);
        String id,request;
        try{
            var a=s.login(alice,"Alice",15);
            var b=s.login(bob,"Bob",15);
            s.personal.updateOnline(Map.of(bob,"Bob",alice,"Alice"));
            post(a,"/mine/upload/track.wav",Path.of(args[0]),200);
            id=s.personal.players.get(alice).d.tracks.keySet().iterator().next();
            post(a,"/mine/share",id+":alice",409);
            post(a,"/mine/share",id+":unknown",409);
            post(a,"/mine/share",id+":bOb",200);
            post(a,"/mine/share",id+":Bob",409);
            var lib=s.personal.players.get(bob);
            assert lib.d.tracks.isEmpty()&&lib.inbox().size()==1;
            request=lib.inbox().getFirst().id();
            assert post(b,"/mine/state","",200).contains(request);
            assert !post(a,"/mine/state","",200).contains(request);
            post(a,"/mine/accept",request,409);
            post(b,"/mine/decline",request,200);
            assert lib.d.tracks.isEmpty()&&lib.inbox().isEmpty();
            s.personal.cooldown.clear();
            s.personal.updateOnline(Map.of());
            post(a,"/mine/share",id+":Bob",200);
            request=lib.inbox().getFirst().id();
            post(b,"/mine/upload/other.wav",Path.of(args[0]),200);
        }finally{s.close();}
        s=open(root,1);
        try{
            var a=s.login(alice,"Alice",15);var b=s.login(bob,"NewNick",15);
            var e=s.login(eve,"Eve",15);
            post(e,"/mine/create","",200);post(e,"/mine/decline",request,409);
            post(b,"/mine/accept",request,409);
            var lib=s.personal.players.get(bob);
            assert lib.inbox().size()==1;
            post(b,"/mine/delete",lib.d.tracks.keySet().iterator().next(),200);
            post(b,"/mine/accept",request,200);
            post(b,"/mine/accept",request,409);
            assert lib.d.tracks.size()==1&&lib.inbox().isEmpty();
            var song=lib.d.tracks.values().iterator().next();
            assert !song.id().equals(id)&&song.status().equals("private");
            assert Files.mismatch(lib.file(song.id()),s.personal.players.get(alice).file(id))==-1;
            post(a,"/mine/share",id+":Eve",200);
            post(a,"/mine/delete",id,200);
            assert s.personal.incoming(eve)==0;
            assert Files.isRegularFile(lib.file(song.id()));
            post(b,"/mine/play",song.id(),200);
            s.scan();assert s.tracks.isEmpty();
            System.out.println("Gift acceptance, offline delivery, quotas, restart, rejection, isolation PASS");
        }finally{s.close();http.close();}
    }
}
