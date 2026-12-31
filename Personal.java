package volna;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class Personal implements AutoCloseable {
    static final long MB=1048576;
    final Station s;
    final Path root;
    final long quota, single;
    final int seconds;
    final Map<UUID,Library> players=new ConcurrentHashMap<>();
    final Set<UUID> uploading=ConcurrentHashMap.newKeySet();
    final Semaphore slots=new Semaphore(2);
    final ScheduledExecutorService saver=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("Volna-save").factory());
    record Track(String id,String title,long bytes,long frames,String status){
        Track mark(String v){return new Track(id,title,bytes,frames,v);}
    }
    record Gift(String id,UUID sender,String name,String track,String title,long bytes,long frames,long expires){}
    volatile Map<UUID,String> online=Map.of();
    final Set<UUID> copying=ConcurrentHashMap.newKeySet();
    final Map<UUID,Long> cooldown=new ConcurrentHashMap<>();
    void updateOnline(Map<UUID,String> names){
        online=Map.copyOf(names);
        names.forEach((id,name)->{
            Library l=players.get(id);
            if(l!=null)l.d.name=name;
        });
    }
    Library recipient(String nick)throws IOException{
        require(!nick.isBlank()&&nick.length()<=64,"Укажи ник игрока");
        var names=online;
        for(var e:names.entrySet())if(e.getValue().equalsIgnoreCase(nick))
            return create(new Station.User(e.getKey(),e.getValue(),0));
        Library match=null;
        for(var l:players.values())if(!names.containsKey(l.id)&&l.d.name.equalsIgnoreCase(nick)){
            require(match==null,"Ник неоднозначен. Попроси друга зайти в игру");
            match=l;
        }
        require(match!=null,"Игрок не найден. Попроси друга зайти на сервер или создать «Мою волну»");
        return match;
    }
    int incoming(UUID id){
        var l=players.get(id);
        if(l==null)return 0;
        return l.inbox().size();
    }
    void share(Library from,String arg)throws IOException{
        int split=arg.indexOf(':');
        require(split>0,"Нужны песня и ник");
        Track t;
        synchronized(from){t=from.get(arg.substring(0,split));}
        Library to=recipient(arg.substring(split+1).strip());
        require(!to.id.equals(from.id),"Выбери другого игрока");
        long now=System.currentTimeMillis();
        to.inbox();
        synchronized(to){
            require(to.d.incoming.size()<30,"Входящие друга заполнены");
            require(to.d.incoming.values().stream().noneMatch(g->g.sender.equals(from.id)&&g.track.equals(t.id)),"Заявка уже отправлена");
            require(to.d.incoming.values().stream().filter(g->g.sender.equals(from.id)).count()<5,"Не более пяти ожидающих заявок одному другу");
            synchronized(cooldown){
                require(now>=cooldown.getOrDefault(from.id,0L),"Подожди несколько секунд перед следующей отправкой");
                cooldown.put(from.id,now+3000);
            }
            String id=UUID.randomUUID().toString();
            to.d.incoming.put(id,new Gift(id,from.id,from.d.name,t.id,t.title,t.bytes,t.frames,now+TimeUnit.DAYS.toMillis(7)));
        }
        to.save();
    }
    void respond(Library to,String key,boolean accept)throws IOException{
        Gift g;
        synchronized(to){
            g=to.d.incoming.get(key);
            require(g!=null,"Заявка уже закрыта");
            if(!accept)to.d.incoming.remove(key);
        }
        if(!accept){to.save();return;}
        require(copying.add(to.id),"Дождись завершения копирования");
        Path tmp=null;
        try{
            var from=players.get(g.sender);
            require(from!=null&&g.expires>System.currentTimeMillis(),"Заявка устарела");
            synchronized(to){checkSpace(to,g);}
            require(root.toFile().getUsableSpace()>g.bytes+256*MB,"Мало места на сервере");
            synchronized(from){from.get(g.track);}
            tmp=Files.createTempFile(to.dir,".gift-",".part");
            try(var in=Files.newInputStream(from.file(g.track),NOFOLLOW_LINKS)){
                Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);
            }
            require(Files.size(tmp)==g.bytes,"Запись изменилась");
            String id=UUID.randomUUID().toString();
            synchronized(from){from.get(g.track);}
            synchronized(to){
                require(to.d.incoming.get(key)==g,"Заявка уже закрыта");
                checkSpace(to,g);
                Files.move(tmp,to.file(id));
                to.d.tracks.put(id,new Track(id,g.title,g.bytes,g.frames,"private"));
                to.d.incoming.remove(key);
            }
            to.save();
        }finally{
            copying.remove(to.id);
            if(tmp!=null)Files.deleteIfExists(tmp);
        }
    }
    void checkSpace(Library l,Gift g){
        require(l.used()+g.bytes<=quota&&l.d.tracks.size()<500,"Недостаточно места. Освободи место и прими заявку снова");
    }

    static class Data{
        volatile String name="";
        String selected="",list="";
        Map<String,Gift> incoming=new LinkedHashMap<>();
        boolean personal=false, paused=true,shuffle=false,repeat=false;
        int volume=80;
        long frame;
        Map<String,Track> tracks=new LinkedHashMap<>();
        Map<String,List<String>> lists=new LinkedHashMap<>();
    }
    static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    static Path folder(Path p)throws IOException{
        Files.createDirectories(p);
        if(!Files.isDirectory(p,NOFOLLOW_LINKS))throw new IOException("Folder unavailable");
        return p;
    }
    Personal(Station s,int mb,int fileMB,int minutes)throws IOException{
        this.s=s;root=folder(s.root.resolveSibling("players")).toRealPath();
        quota=Math.clamp(mb,1,50000)*MB;single=Math.clamp(fileMB,1,100)*MB;seconds=60*Math.clamp(minutes,1,60);
        try(var dirs=Files.list(root)){
            for(Path dir:dirs.filter(p->Files.isDirectory(p,NOFOLLOW_LINKS)).toList()){
                try{
                    UUID id=UUID.fromString(dir.getFileName().toString());
                    if(id.toString().equals(dir.getFileName().toString()))players.put(id,new Library(id));
                }catch(Exception e){s.log("Не удалось открыть личную папку "+dir.getFileName());}
            }
        }
        saver.scheduleWithFixedDelay(this::flush,5,5,TimeUnit.SECONDS);
    }
    Library create(Station.User u)throws IOException{
        Library l=players.get(u.uuid());
        if(l==null)synchronized(players){
            l=players.get(u.uuid());
            if(l==null){
                l=new Library(u.uuid());l.d.name=u.name();l.save();players.put(u.uuid(),l);
            }
        }
        synchronized(l){l.d.name=u.name();}
        return l;
    }
    void flush(){
        for(var l:players.values())try{l.save();}catch(Exception e){s.log("Ошибка сохранения "+l.id);}
    }
    public void close(){saver.shutdownNow();flush();}
    final class Library{
        final UUID id;
        final Path dir,meta;
        final Data d;
        volatile Transport playing;
        volatile boolean connected;
        volatile String error="";
        String lastJson="";
        Library(UUID id)throws IOException{
            this.id=id;dir=folder(root.resolve(id.toString()));meta=dir.resolve("library.json");
            if(Files.isSymbolicLink(meta))throw new IOException();
            d=Files.exists(meta)?s.json.fromJson(Files.readString(meta),Data.class):new Data();
            d.tracks.entrySet().removeIf(e->!e.getKey().equals(e.getValue().id())||!Files.isRegularFile(file(e.getKey()),NOFOLLOW_LINKS));
            d.lists.values().forEach(v->v.retainAll(d.tracks.keySet()));
            if(d.tracks.containsKey(d.selected))select(d.selected,d.frame,d.paused);
            else d.selected="";
        }
        Path file(String key){require(UUID.fromString(key).toString().equals(key),"Неверный ID");return dir.resolve(key+".wav");}
        final Object writeLock=new Object();
        void save()throws IOException{
            synchronized(writeLock){
                String json;
                synchronized(this){
                    if(playing!=null)d.frame=(long)playing.position;
                    json=s.json.toJson(d);
                }
                if(json.equals(lastJson))return;
                Path tmp=Files.createTempFile(dir,".meta-",".tmp");
                try{
                    Files.writeString(tmp,json);
                    try{Files.move(tmp,meta,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                    catch(AtomicMoveNotSupportedException e){Files.move(tmp,meta,StandardCopyOption.REPLACE_EXISTING);}
                    lastJson=json;
                }finally{Files.deleteIfExists(tmp);}
            }
        }
        long used(){return d.tracks.values().stream().mapToLong(Track::bytes).sum();}
        Track get(String key){Track t=d.tracks.get(key);require(t!=null,"Песня не найдена");return t;}
        List<Gift> inbox(){
            List<Gift> pending;
            synchronized(this){pending=new ArrayList<>(d.incoming.values());}
            long now=System.currentTimeMillis();
            for(var g:pending){
                var source=players.get(g.sender);
                boolean valid=false;
                if(source!=null&&g.expires>now)synchronized(source){valid=source.d.tracks.containsKey(g.track);}
                if(!valid)synchronized(this){d.incoming.remove(g.id,g);}
            }
            synchronized(this){return new ArrayList<>(d.incoming.values());}
        }
        Map<String,Object> snapshot(){
            var m=view();m.put("incoming",inbox());return m;
        }

        synchronized Map<String,Object> view(){
            Map<String,Object> m=new LinkedHashMap<>();
            m.put("created",true);m.put("used",used());m.put("quota",quota);m.put("limit",single);m.put("minutes",seconds/60);
            m.put("connected",connected);m.put("error",error);
            m.put("tracks",new ArrayList<>(d.tracks.values()));m.put("lists",new ArrayList<>(d.lists.keySet()));
            m.put("items",new ArrayList<>(items()));m.put("list",d.list);
            m.put("personal",d.personal);m.put("paused",d.paused);m.put("selected",d.selected);
            m.put("volume",d.volume);m.put("shuffle",d.shuffle);m.put("repeat",d.repeat);
            m.put("position",playing==null?0:playing.position/48000);
            m.put("stream",playing==null?"":playing.id);
            return m;
        }
        List<String> items(){return d.lists.containsKey(d.list)?d.lists.get(d.list):new ArrayList<>(d.tracks.keySet());}
        void select(String key,long frame,boolean pause){
            Track t=get(key);
            Transport tr=new Transport(file(key).toFile());
            tr.length=t.frames();tr.change("seek",tr.id+":"+frame/48000.0);
            d.selected=key;d.paused=pause;error="";playing=tr;
        }
        synchronized int volume(){return d.volume;}
        synchronized boolean isPersonal(){return d.personal;}
        synchronized boolean toggle(){return d.personal=!d.personal;}
        synchronized Transport active(){return d.personal&&!d.paused?playing:null;}
        synchronized void next(int step,boolean automatic){
            var v=items();int idx=v.indexOf(d.selected);
            if(v.isEmpty()){d.paused=true;return;}
            if(automatic&&d.repeat&&idx>=0){select(d.selected,0,false);return;}
            if(d.shuffle&&v.size()>1)idx=idx<0?0:(idx+ThreadLocalRandom.current().nextInt(1,v.size()))%v.size();
            else{
                idx+=step;
                if(automatic&&idx>=v.size()){select(v.get(0),0,true);return;}
                idx=Math.floorMod(idx,v.size());
            }
            select(v.get(idx),0,false);
        }
        synchronized void finished(Transport tr,boolean failed){
            if(playing!=tr)return;
            if(failed){d.paused=true;error="Ошибка воспроизведения. Проверьте файл и Plasmo Voice.";}
            else if(active()==tr)next(1,true);
        }
        synchronized void remove(String key)throws IOException{
            get(key);
            if(d.selected.equals(key)){d.selected="";playing=null;d.paused=true;d.frame=0;}
            Files.deleteIfExists(file(key));d.tracks.remove(key);d.lists.values().forEach(v->v.remove(key));
        }
        synchronized void command(String cmd,String arg)throws IOException{
            switch(cmd){
                case "mode" -> d.personal=arg.equals("mine");
                case "play" -> {select(arg,0,false);d.personal=true;}
                case "pause" -> d.paused=true;
                case "resume" -> {
                    require(playing!=null||!items().isEmpty(),"Сначала загрузите песню");
                    if(playing==null)select(items().get(0),0,false);
                    d.personal=true;d.paused=false;
                }
                case "next","prev" -> {next(cmd.equals("next")?1:-1,false);d.personal=true;}
                case "seek" -> {require(playing!=null,"Выберите трек");String err=playing.change("seek",arg);require(err.isEmpty(),err);}
                case "volume" -> d.volume=Math.clamp(Integer.parseInt(arg),0,100);
                case "shuffle" -> d.shuffle=!d.shuffle;
                case "repeat" -> d.repeat=!d.repeat;
                case "newlist" -> {
                    require(!arg.isBlank()&&arg.length()<=48&&!d.lists.containsKey(arg)&&d.lists.size()<32,"Проверьте название. Максимум 32 списка");
                    d.lists.put(arg,new ArrayList<>());d.list=arg;
                }
                case "list" -> {require(arg.isEmpty()||d.lists.containsKey(arg),"Нет списка");d.list=arg;}
                case "droplist" -> {d.lists.remove(d.list);d.list="";}
                case "add","exclude" -> {
                    get(arg);var v=d.lists.get(d.list);require(v!=null,"Выберите плейлист");
                    if(cmd.equals("exclude"))v.remove(arg);else if(!v.contains(arg))v.add(arg);
                }
                case "delete" -> remove(arg);
                case "offer" -> {
                    var t=get(arg);require(t.status().equals("private"),"Песня уже отправлена");
                    require(d.tracks.values().stream().filter(a->a.status().equals("pending")).count()<10,"Уже есть 10 заявок");
                    d.tracks.put(arg,t.mark("pending"));
                }
                default -> throw new IllegalArgumentException("Неизвестная команда");
            }
        }
    }
    void upload(HttpExchange x,Station.User u,String key,String name)throws Exception{
        require(name.matches("(?i)[^/\\\\:<>\"|?*\\p{Cntrl}]{1,120}\\.(mp3|wav|ogg)")&&!name.startsWith("."),"Нужен файл MP3, WAV или OGG Vorbis");
        var l=create(u);
        require(uploading.add(u.uuid()),"Дождитесь завершения загрузки");
        try{
            require(slots.tryAcquire(),"Конвертер занят. Повторите позже");
            Path src=null,out=null;
            try{
                require(root.toFile().getUsableSpace()>single+seconds*96000L+256*MB,"Мало места на сервере");
                src=Files.createTempFile(l.dir,".incoming-",name.substring(name.length()-4));
                try(var sink=Files.newOutputStream(src)){
                    byte[] b=new byte[32768];long bytes=0;
                    for(int n;(n=x.getRequestBody().read(b))>=0;){
                        bytes+=n;require(bytes<=single,"Файл больше "+single/MB+" МиБ");sink.write(b,0,n);
                    }
                }
                out=Wav.convert(src.toFile(),l.dir,seconds*96000L).toPath();
                long bytes=Files.size(out),frames;
                try(var in=AudioSystem.getAudioInputStream(out.toFile())){
                    frames=in.getFrameLength();
                    require(in.getFormat().matches(Wav.TARGET)&&frames>0&&frames<=seconds*48000L&&frames*2<=bytes,"Проверьте длительность и формат");
                }
                String id=UUID.randomUUID().toString();
                synchronized(l){
                    require(s.sessions.get(key)==u&&u.expires()>System.currentTimeMillis(),"Сеанс завершён");
                    require(l.used()+bytes<=quota&&l.d.tracks.size()<500,"Недостаточно места в личной библиотеке");
                    Files.move(out,l.file(id));
                    l.d.tracks.put(id,new Track(id,name.substring(0,name.length()-4),bytes,frames,"private"));
                }
                l.save();
            }finally{
                slots.release();
                if(src!=null)Files.deleteIfExists(src);
                if(out!=null)Files.deleteIfExists(out);
            }
        }finally{uploading.remove(u.uuid());}
    }
    void moderate(HttpExchange x,String cmd,String arg,String key)throws Exception{
        if(!s.admins.contains(key)){s.send(x,403,"Только OP");return;}
        if(cmd.equals("catalog")){
            List<Object> list=new ArrayList<>();
            for(var l:players.values())synchronized(l){
                list.add(Map.of("owner",l.id,"name",l.d.name,"tracks",new ArrayList<>(l.d.tracks.values())));
            }
            s.send(x,200,list);return;
        }
        String[] parts=arg.split("/",2);require(parts.length==2,"Проверьте заявку");
        Library l=players.get(UUID.fromString(parts[0]));require(l!=null,"Нет библиотеки");
        String id=parts[1];Track t;
        synchronized(l){t=l.get(id);}
        if(cmd.equals("preview")){
            require(t.status().equals("pending"),"Прослушивание доступно только для заявок");
            try(var in=Files.newInputStream(l.file(id),NOFOLLOW_LINKS)){
                x.getResponseHeaders().set("Content-Type","audio/wav");
                x.getResponseHeaders().set("Cache-Control","no-store");
                x.sendResponseHeaders(200,t.bytes());in.transferTo(x.getResponseBody());
            }
            return;
        }
        if(cmd.equals("delete"))l.remove(id);
        else{
            require(t.status().equals("pending"),"Заявка уже рассмотрена");
            if(cmd.equals("approve")){
                require(s.root.toFile().getUsableSpace()>t.bytes()+256*MB,"Мало места на сервере");
                Path tmp=Files.createTempFile(s.root,".approve-",".tmp");
                try{
                    try(var in=Files.newInputStream(l.file(id),NOFOLLOW_LINKS)){Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);}
                    synchronized(l){
                        require(s.admins.contains(key)&&l.get(id)==t,"Проверьте права и заявку");
                        Path target=folder(folder(s.root.resolve("approved")).resolve(id));
                        String title=t.title().replaceAll("^[. ]+","").replaceAll("[. ]+$","");
                        if(title.isEmpty()||title.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>210)title="Track "+id;
                        Files.move(tmp,target.resolve(title+".wav"));
                        l.d.tracks.put(id,t.mark("approved"));
                        if(s.wav!=null)s.wav.dirty.set(true);
                    }
                }finally{Files.deleteIfExists(tmp);}
            }else synchronized(l){
                require(cmd.equals("reject")&&l.get(id)==t,"Проверьте заявку");
                l.d.tracks.put(id,t.mark("rejected"));
            }
        }
        l.save();s.send(x,200,"Готово");
    }
    void handle(HttpExchange x,String path,Station.User u,String key)throws IOException{
        try{
            if(path.startsWith("/mine/upload/")){
                upload(x,u,key,path.substring(13));s.send(x,200,"Добавлено");return;
            }
            byte[] b=x.getRequestBody().readNBytes(513);require(b.length<=512,"Слишком длинный запрос");
            String value=new String(b,java.nio.charset.StandardCharsets.UTF_8).strip();
            if(path.startsWith("/review/")){moderate(x,path.substring(8),value,key);return;}
            var l=players.get(u.uuid());
            String cmd=path.substring(6);
            if(l!=null)synchronized(l){l.d.name=u.name();}
            if(cmd.equals("state")){
                s.send(x,200,l==null?Map.of("created",false):l.snapshot());return;
            }
            if(cmd.equals("create")){l=create(u);l.command("mode","mine");l.save();}
            else{
                require(l!=null,"Создайте свою волну");
                switch(cmd){
                    case "share" -> share(l,value);
                    case "accept","decline" -> respond(l,value,cmd.equals("accept"));
                    default -> {l.command(cmd,value);l.save();}
                }
            }
            s.send(x,200,l.snapshot());
        }catch(IllegalArgumentException ex){s.send(x,409,ex.getMessage());}
        catch(Exception|LinkageError ex){s.log("Личная библиотека "+u.uuid()+" • "+ex.getClass().getSimpleName());s.send(x,422,"Проверьте аудиофайл, лимит длительности и место на диске");}
    }
}
