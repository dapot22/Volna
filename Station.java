package volna;
import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Station {
    record User(UUID uuid,String name,long expires){}
    record Song(String id,String title,String artist,boolean available){}
    record Order(Song song,String by,UUID owner){}
    record Air(Song song,String by){}
    static Air show(Order o){return o==null?null:new Air(o.song,o.by);}
    final Map<String,User> sessions=new ConcurrentHashMap<>();
    final ArrayDeque<Order> queue=new ArrayDeque<>();
    final Path root;
    final int frequency,limit;
    final Gson json=new Gson();
    final ExecutorService pool=Executors.newFixedThreadPool(6);
    volatile Map<String,Song> tracks=Map.of();
    Map<String,File> files=Map.of();
    volatile Order current;
    String notice="";
    volatile Personal personal;
    volatile Transport transport;
    HttpServer server;
    byte[] page;
    static final Set<String> themes=Set.of("auto","winter","spring","summer","autumn","newyear","love","march","halloween");
    volatile String theme="auto";
    static String seasonal(java.time.LocalDate date){
        int m=date.getMonthValue(),d=m*100+date.getDayOfMonth();
        if(d>=1220||d<=108)return "newyear";
        if(d==214)return "love";
        if(d==308)return "march";
        if(d>=1025&&d<=1101)return "halloween";
        return List.of("winter","spring","summer","autumn").get(m%12/3);
    }
    synchronized void saveTheme(HttpExchange x,String key,String value)throws IOException{
        User u=sessions.get(key);
        if(u==null||u.expires<=System.currentTimeMillis()||!admins.contains(key)){send(x,403,"Только OP в игре");return;}
        if(!themes.contains(value)){send(x,400,"Неизвестная тема");return;}
        try{
            Path tmp=Files.writeString(root.resolve(".theme.tmp"),value);
            Files.move(tmp,root.resolve(".theme"),StandardCopyOption.REPLACE_EXISTING);
            theme=value;
        }catch(IOException e){send(x,500,"Не удалось сохранить тему");return;}
        send(x,200,"OK");
    }
    Station(Path root,int frequency,int limit)throws IOException{
        this.root=Files.createDirectories(root);
        Path setting=root.resolve(".theme");
        if(Files.isRegularFile(setting)){
            String saved=Files.readString(setting).strip();
            if(themes.contains(saved))theme=saved;
        }
        this.frequency=frequency;
        this.limit=Math.max(1,limit);

    }
    void installRadio() throws IOException{
        Path dir=Files.createDirectories(root.resolveSibling("volna-radio"));
        String[] titles={"Снег за окном","Пиксельный экспресс","Зимний неон"};
        for(int i=0;i<titles.length;i++){
            Path dest=dir.resolve("Volna FM - "+titles[i]+".mp3");
            if(Files.isRegularFile(dest,LinkOption.NOFOLLOW_LINKS)&&Files.size(dest)>0)continue;
            Path tmp=Files.createTempFile(dir,"sound-",".part");
            try(var in=Station.class.getResourceAsStream("/radio/"+i+".mp3")){
                if(in==null)throw new IOException("Отсутствует запись "+i);
                Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(tmp);}
        }
        builtin=dir;

    }
    volatile Path builtin;
    volatile Path shared;
    final ArrayDeque<String> events=new ArrayDeque<>();
    String inventory="Сканирование ещё не завершено";
    boolean busyLast;
    synchronized void log(String message){
        if(events.size()>=80)events.removeFirst();
        events.addLast(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)+"  "+message);
    }
    synchronized String report(){
        return "Volna 3.2.0 • Java "+Runtime.version().feature()+" • время UTC\n"+
            "Частота "+frequency+" • готово "+tracks.size()+" • "+(wav==null?"":wav.status())+"\n"+
            inventory+"\nРежим: "+mode+" • заказов "+queue.size()+" • в подборке "+program.size()+
            " • остановлено: "+(hold?"да":"нет")+" • радио занято: "+(busyLast?"да":"нет")+"\n"+
            "События с запуска (последние 80)\n"+String.join("\n",events);
    }
    private long revision;
    static String normalize(String s){
        return s.toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("[–—]","-").replaceAll("\\s+"," ").strip();
    }
    void scan() throws IOException{
        long before;
        synchronized(this){before=revision;}
        Map<String,Song> library=new LinkedHashMap<>();
        Map<String,File> paths=new HashMap<>();

        int primary=0,duplicates=0,unreadable=0;
        List<Path> dirs=new ArrayList<>(List.of(root));
        Path extra=shared;
        if(extra!=null&&Files.isDirectory(extra,LinkOption.NOFOLLOW_LINKS)&&!Files.isSameFile(root,extra))dirs.add(extra);
        boolean hasShared=dirs.size()==2;
        if(builtin!=null&&!dirs.contains(builtin))dirs.add(builtin);
        int fm=0;
        for(Path dir:dirs)try(var list=Files.walk(dir,10)){
            for(Path path:list.filter(p->!dir.relativize(p).toString().startsWith(".")).sorted().toList()){
                if(personal!=null&&path.toAbsolutePath().normalize().startsWith(personal.root))continue;
                String file=path.getFileName().toString();
                if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!file.matches("(?i).+\\.(mp3|wav|ogg)"))continue;
                if(!Files.isReadable(path)){unreadable++;continue;}
                String base=file.substring(0,file.length()-4);
                base=base.replaceAll(" +[–—] +"," - ");String[] parts=base.split(" - ",3);
                boolean linked=(parts.length==3||parts.length==2&&parts[0].matches("[0-9]{5,20}")) && parts[0].matches("[0-9]{1,20}");
                String relative=(dir.equals(root)?"":"shared/")+dir.relativize(path);
                String id=dir.equals(builtin)?"fm-"+UUID.nameUUIDFromBytes(file.getBytes(UTF_8)):linked?parts[0]:base.matches("[0-9]{5,20}")?base:"local-"+UUID.nameUUIDFromBytes(relative.getBytes(UTF_8));
                File prepared=wav==null?path.toFile():wav.prepare(path);
                if(prepared==null)continue;
                if(paths.putIfAbsent(id,prepared)!=null){
                    duplicates++;
                    id="local-"+UUID.nameUUIDFromBytes(relative.getBytes(UTF_8));
                    paths.put(id,prepared);
                }
                String[] labels=linked?(parts.length==3?new String[]{parts[1],parts[2]}:new String[]{parts[1]}):base.split(" - ",2);
                if(dir.equals(root))primary++;
                if(dir.equals(builtin))fm++;
                Song song=new Song(id,labels[labels.length-1],labels.length==2?labels[0]:"Медиатека",true);
                library.put(id,song);
            }
        }
        synchronized(this){
            if(revision!=before)return;
            revision++;
            String info="Volna/audio: "+primary+" • library-path: "+(extra==null?"выключен":hasShared?String.valueOf(paths.size()-primary-fm):"недоступен или совпадает с основной папкой")+
                " • Volna FM "+fm+" • дубликатов ID "+duplicates+" • нечитаемых "+unreadable+" • с ID "+library.keySet().stream().filter(k->k.matches("[0-9]+")).count()+
                " • конвертация в PCM 48 кГц";
            if(!info.equals(inventory))log("Сканирование: "+info);
            inventory=info;
            files=paths;
            tracks=Collections.unmodifiableMap(library);
            rotation=mode.equals("Моя медиатека")?library.keySet().stream().filter(k->!k.startsWith("fm-")).toList():rotation.stream().filter(paths::containsKey).toList();
            program.removeIf(id->!paths.containsKey(id));
            queue.removeIf(o->!paths.containsKey(o.song.id));
        }
    }
    synchronized String login(UUID uuid,String name,int minutes){
        long now=System.currentTimeMillis();
        sessions.values().removeIf(u->u.uuid.equals(uuid)||u.expires<=now);
        String key=UUID.randomUUID().toString();
        sessions.put(key,new User(uuid,name,now+60000L*Math.max(1,minutes)));
        return key;
    }

    Predicate<UUID> operator=id->false;
    volatile Set<String> admins=Set.of();
    record Action(String key,String cmd,String arg,List<String> ids,CompletableFuture<String> result){}
    final BlockingQueue<Action> actions=new ArrayBlockingQueue<>(32);
    final ArrayDeque<String> program=new ArrayDeque<>();
    List<String> rotation=List.of();
    String mode="Только заказы";
    boolean hold=false,requests=true;
    void drain(Runnable stop){
        Set<String> active=new HashSet<>();
        long now=System.currentTimeMillis();
        sessions.forEach((key,u)->{
            if(u.expires<=now)sessions.remove(key,u);
            else if(operator.test(u.uuid))active.add(key);
        });
        admins=Set.copyOf(active);
        for(int i=0;i<8;i++){
            Action a=actions.poll();
            if(a==null)break;
            if(a.result.isDone())continue;
            try{a.result.complete(apply(a,stop));}
            catch(Exception ex){a.result.complete("Ошибка управления эфиром");}
        }
    }
    synchronized String apply(Action a,Runnable stop){
        User u=sessions.get(a.key);
        if(u==null||u.expires<=System.currentTimeMillis()||!operator.test(u.uuid))return "Нет прав оператора";
        Song song=tracks.get(a.arg);
        switch(a.cmd){
            case "play","next" -> {
                if(song==null)return "Файл не найден";
                if(queue.size()>=100&&queue.stream().noneMatch(o->o.song.id.equals(a.arg)))return "Очередь заполнена";
                queue.removeIf(o->o.song.id.equals(a.arg));
                queue.addFirst(new Order(song,u.name,u.uuid));
                if(a.cmd.equals("play")){stop.run();current=null;hold=false;}
            }
            case "remove" -> queue.removeIf(o->o.song.id.equals(a.arg));
            case "pause","unpause","speed","seek","jump" -> {
                if(current==null||transport==null)return "Сейчас нет песни в эфире";
                return transport.change(a.cmd,a.arg);
            }
            case "skip" -> {stop.run();current=null;}
            case "stop" -> {hold=true;stop.run();current=null;}
            case "resume" -> hold=false;
            case "clear" -> queue.clear();
            case "close" -> requests=false;
            case "open" -> requests=true;
            case "off" -> {rotation=List.of();program.clear();mode="Только заказы";}
            case "fm","mix","winter","list","holiday" -> {
                List<String> ids=new ArrayList<>();
                if(a.cmd.equals("holiday")){
                    for(String id:tracks.keySet())if(!id.startsWith("fm-"))ids.add(id);
                }else if(a.cmd.equals("fm")){
                    for(String id:tracks.keySet())if(id.startsWith("fm-"))ids.add(id);
                }else if(a.cmd.equals("mix")||a.cmd.equals("winter")){
                    for(Song s:tracks.values())if(a.cmd.equals("mix")||
                        (s.artist+" "+s.title).toLowerCase(Locale.ROOT).matches(".*(новогод|новый год|новым годом|рождеств|christmas|new year|jingle|зимн|снег|winter).*"))ids.add(s.id);
                }else for(String id:a.ids)if(tracks.containsKey(id))ids.add(id);
                log(a.cmd+" • запрошено "+a.ids.size()+" • найдено "+ids.size()+" • файлов "+tracks.size()+(ids.isEmpty()?" • запуск не выполнен, до WAV и радио не дошло":""));
                if(ids.isEmpty())return tracks.isEmpty()?"Радио не видит аудиозаписей. Проверьте путь library-path и /volna status.":a.ids.isEmpty()?"Для этого режима подходящих записей нет.":"Доступно 0 из "+a.ids.size()+". В медиатеке "+tracks.size()+" записей, но ни одна не совпала с подборкой.";
                mode=switch(a.cmd){
                    case "holiday"->"Моя медиатека";
                    case "fm"->"Volna FM";
                    case "mix"->"Вся медиатека";
                    case "winter"->"Новогодний микс";
                    default->"Плейлист";
                };
                boolean repeat=Set.of("fm","mix","winter","holiday").contains(a.cmd);
                rotation=repeat?List.copyOf(ids):List.of();
                program.clear();
                if(repeat)Collections.shuffle(ids);
                program.addAll(ids);
                hold=false;
                if(current!=null&&current.owner==null){stop.run();current=null;}
                return "В подборке "+ids.size()+" • пропущено "+Math.max(0,a.ids.size()-ids.size());
            }
            default -> {return "Неизвестная команда";}
        }
        return "";
    }
    void control(HttpExchange x,String key,String cmd,String arg)throws IOException{
        if(!admins.contains(key)){send(x,403,"Нужны права OP и присутствие в игре");return;}
        List<String> ids=List.of();
        if(cmd.equals("list"))ids=Arrays.asList(arg.split(","));
        var result=new CompletableFuture<String>();
        if(!actions.offer(new Action(key,cmd,arg,ids,result))){send(x,429,"Повторите позже");return;}
        String msg;
        try{msg=result.get(5,TimeUnit.SECONDS);}
        catch(Exception e){result.cancel(false);send(x,503,"Сервер занят");return;}
        send(x,msg.isEmpty()||msg.startsWith("В подборке " )&&!msg.contains("нет")?200:409,msg);
    }
    synchronized String order(String id,User u){
        if(!requests)return "Приём заказов отключён";
        Song song=tracks.get(id);
        if(song==null)return "Запись отсутствует в медиатеке";
        if((current!=null&&current.song.id.equals(id))||queue.stream().anyMatch(o->o.song.id.equals(id)))return "Уже в эфире или очереди";
        if(queue.size()>=100||queue.stream().filter(o->o.owner.equals(u.uuid)).count()>=limit)return "Достигнут лимит заказов";
        queue.add(new Order(song,u.name,u.uuid));
        return "";
    }
    synchronized void clear(){queue.clear();}
    Wav wav;
    synchronized void tick(boolean busy,Predicate<File> play){
        if(busyLast!=busy){busyLast=busy;log(busy?"Радио сообщает о трансляции":"Радио освободилось");}
        if(busy)return;
        transport=null;
        current=null;
        if(hold)return;
        Order next=queue.poll();
        if(next==null){
            if(program.isEmpty()&&!rotation.isEmpty()){
                var shuffled=new ArrayList<>(rotation);
                Collections.shuffle(shuffled);
                program.addAll(shuffled);
            }
            while(!program.isEmpty()&&next==null){
                Song song=tracks.get(program.removeFirst());
                if(song!=null)next=new Order(song,mode,null);
            }
            if(next==null)mode="Только заказы";
        }
        if(next==null)return;
        notice="Не удалось запустить «"+next.song.title+"». Проверьте файл и приёмники.";
        File file=files.get(next.song.id);
        if(file!=null&&Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)&&play.test(file)){

            current=next;
            notice="";
            log("Simple Voice Radio принял запись • частота "+frequency);
        }else log("Simple Voice Radio не запустил запись или WAV недоступен");
    }
    synchronized Object state(User user,String key){
        Map<String,Object> data=new HashMap<>();
        data.put("admin",admins.contains(key));
        data.put("theme",theme.equals("auto")?seasonal(java.time.LocalDate.now()):theme);
        if(admins.contains(key))data.put("themeMode",theme);
        data.put("mode",mode);
        data.put("hold",hold);
        data.put("requests",requests);
        if(personal!=null)data.put("incoming",personal.incoming(user.uuid));
        if(admins.contains(key))data.put("upcoming",program.stream().limit(5).map(tracks::get).toList());
        data.put("librarySize",tracks.size());
        data.put("name",user.name);
        data.put("frequency",frequency);
        data.put("now",show(current));
        Transport t=current==null?null:transport;
        data.put("seconds",t==null?0:(long)t.position/48000);
        data.put("duration",t==null?0:t.length/48000.0);
        data.put("position",t==null?0:t.position/48000.0);
        data.put("paused",t!=null&&t.settings.paused());
        data.put("speed",t==null?1:t.settings.speed());
        if(t!=null&&admins.contains(key))data.put("stream",t.id);
        data.put("queue",queue.stream().map(Station::show).toList());
        if(admins.contains(key)&&wav!=null)data.put("conversion",wav.status());
        data.put("notice",notice);
        return data;
    }
    final Semaphore uploadSlot=new Semaphore(1);
    void upload(HttpExchange x,String key)throws IOException{
        if(!admins.contains(key)){send(x,403,"Только OP");return;}
        if(!uploadSlot.tryAcquire()){send(x,429,"Загрузка занята");return;}
        Path tmp=null;
        try{
            String name=x.getRequestURI().getPath().substring("/import/".length()).strip();
            if(!name.matches("(?i)[^/\\\\:<>\"|?*\\p{Cntrl}]{1,150}\\.(mp3|wav|ogg)")||name.startsWith(".")||name.getBytes(UTF_8).length>245){
                send(x,400,"Проверьте имя и формат файла");return;
            }
            Path dest=root.resolve(name);
            if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS)){send(x,409,"Имя уже занято");return;}
            tmp=Files.createTempFile(root,".incoming-",".part");
            try(var out=Files.newOutputStream(tmp)){
                byte[] buf=new byte[65536];long bytes=0;
                for(int n;(n=x.getRequestBody().read(buf))!=-1;){
                    bytes+=n;
                    if(bytes>100L*1024*1024){send(x,413,"Лимит 100 МиБ");return;}
                    if(bytes%1048576<n&&root.toFile().getUsableSpace()<128L*1024*1024){send(x,507,"Мало места");return;}
                    out.write(buf,0,n);
                }
                if(bytes<12){send(x,400,"Пустой файл");return;}
            }
            try(var in=Files.newInputStream(tmp)){
                byte[] b=in.readNBytes(12);
                String h=new String(b,java.nio.charset.StandardCharsets.ISO_8859_1);
                boolean valid=switch(name.substring(name.length()-3).toLowerCase(Locale.ROOT)){
                    case "wav" -> h.startsWith("RIFF")&&h.endsWith("WAVE");
                    case "ogg" -> h.startsWith("OggS");
                    default -> h.startsWith("ID3")||((b[0]&255)==255&&(b[1]&224)==224);
                };
                if(!valid){send(x,422,"Содержимое не соответствует формату");return;}
            }
            var user=sessions.get(key);
            if(user==null||user.expires<=System.currentTimeMillis()||!admins.contains(key)){send(x,403,"Сеанс OP завершён");return;}
            Files.move(tmp,dest);
            if(wav!=null)wav.dirty.set(true);
            send(x,200,"Принято");
        }catch(IOException e){send(x,500,"Проверьте доступ и свободное место");}
        finally{uploadSlot.release();if(tmp!=null)Files.deleteIfExists(tmp);}
    }
    void listen(InetSocketAddress addr)throws IOException{
        try(var in=Station.class.getResourceAsStream("/index.html")){page=in.readAllBytes();}
        server=HttpServer.create(addr,32);
        server.setExecutor(pool);
        server.createContext("/",this::handle);
        server.start();
    }
    void close(){
        if(server!=null)server.stop(0);
        if(wav!=null)wav.close();
        pool.shutdownNow();
        if(personal!=null)personal.close();
    }
    void send(HttpExchange x,int status,Object data)throws IOException{
        boolean html=data==page;
        byte[] bytes=html?page:json.toJson(data).getBytes(UTF_8);
        var h=x.getResponseHeaders();
        h.set("Content-Type",(html?"text/html":"application/json")+"; charset=utf-8");
        h.set("Cache-Control","no-store");
        h.set("Referrer-Policy","no-referrer");
        h.set("Content-Security-Policy","default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; media-src blob:; frame-ancestors 'none'; base-uri 'none'");
        x.sendResponseHeaders(status,bytes.length);
        x.getResponseBody().write(bytes);
    }
    void handle(HttpExchange x)throws IOException{
        try(x){
            String path=x.getRequestURI().getPath();
            String method=x.getRequestMethod();
            if(path.equals("/")&&method.equals("GET")){send(x,200,page);return;}
            String key=Objects.toString(x.getRequestHeaders().getFirst("X-Session"),"");
            User u=sessions.get(key);
            long now=System.currentTimeMillis();
            if(u==null||u.expires<=now){send(x,401,"Получите личную ссылку командой /volna в Minecraft");return;}
            if(method.equals("GET")&&path.equals("/logs")){
                if(!admins.contains(key)){send(x,403,"Только OP");return;}
                send(x,200,report());return;
            }
            if(method.equals("GET")&&path.equals("/state")){send(x,200,state(u,key));return;}
            if(!method.equals("POST")){send(x,405,"Неверный запрос");return;}
            if(personal!=null&&(path.startsWith("/mine/")||path.startsWith("/review/"))){personal.handle(x,path,u,key);return;}
            if(path.startsWith("/import/")){upload(x,key);return;}

            int max=path.equals("/admin/list")&&admins.contains(key)?65536:512;
            byte[] raw=x.getRequestBody().readNBytes(max+1);
            if(raw.length>max){send(x,413,"Слишком длинный запрос");return;}
            String q=new String(raw,UTF_8).strip();
            if(path.equals("/admin/theme")){saveTheme(x,key,q);return;}
            if(path.startsWith("/admin/")){control(x,key,path.substring(7),q);return;}
            switch(path){
                case "/order" -> {
                    String error=order(q,u);
                    send(x,error.isEmpty()?200:409,error);
                }
                case "/fm" -> send(x,200,tracks.values().stream().filter(s->s.id.startsWith("fm-")&&normalize(s.artist+" "+s.title).contains(normalize(q))).toList());
                case "/local" -> send(x,200,tracks.values().stream().filter(s->(s.artist+" "+s.title+" "+s.id)
                    .toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))).limit(1000).toList());
                default -> send(x,404,"Не найдено");
            }
        }
    }
}

