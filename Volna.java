package volna;
import dev.nybikyt.simpleVoiceRadio.api.RadioApi;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import java.net.*;
import java.util.*;

public final class Volna extends JavaPlugin {
    Station station;
    Pocket pocket;
    RadioApi api;
    String problem,base;
    int minutes;
    public void onEnable(){

        try {
            saveDefaultConfig();
            api=Objects.requireNonNull(RadioApi.get(),"Simple Voice Radio API недоступен");
            var c=getConfig();
            int freq=c.getInt("frequency");
            if(freq<1 || freq>api.getMaxFrequency()) throw new IllegalArgumentException("Проверьте frequency");
            station=new Station(getDataFolder().toPath().resolve("audio"),freq,c.getInt("per-player"));
            station.personal=new Personal(station,c.getInt("personal.quota-mib",500),c.getInt("personal.upload-mib",30),c.getInt("personal.max-minutes",15));
            station.wav=new Wav(getDataFolder().toPath().resolve("wav-cache"),station::log);
            try{station.installRadio();}catch(java.io.IOException e){station.log("Не удалось установить Volna FM: "+e.getClass().getSimpleName());getLogger().warning("Проверьте доступ к папке volna-radio");}
            String library=c.getString("library-path","plugins/SimpleVoiceRadio/audio").strip();
            if(!library.isEmpty())station.shared=java.nio.file.Path.of(library);
            Station active=station;
            long period=1000L*Math.max(5,c.getInt("scan-seconds",30));
            getServer().getScheduler().runTaskTimerAsynchronously(this,new Runnable(){
                long next;
                public synchronized void run(){
                    if(System.currentTimeMillis()<next&&!active.wav.dirty.get())return;
                    active.wav.dirty.set(false);
                    next=System.currentTimeMillis()+period;
                    try{active.scan();}catch(Exception e){active.log("Сканирование: "+e.getClass().getSimpleName());getLogger().warning("Ошибка медиатеки: "+e);}
                }
            },1L,60L);
            station.operator=id->{
                var p=getServer().getPlayer(id);
                return p!=null && p.isOp();
            };
            var endpoint=Endpoint.parse(c.getString("bind"),c.getString("port"),c.getString("public-url"));
            base=endpoint.url();
            minutes=c.getInt("session-minutes",30);
            getLogger().info("Слушаем "+endpoint.socket());
            station.listen(endpoint.socket());
            Map<UUID,String> notified=new HashMap<>();
            getServer().getScheduler().runTaskTimer(this,()->{
                Map<UUID,String> names=new HashMap<>();
                for(Player player:getServer().getOnlinePlayers()){
                    UUID id=player.getUniqueId();
                    names.put(id,player.getName());
                    var lib=active.personal.players.get(id);
                    if(lib==null)continue;
                    var inbox=lib.inbox();
                    if(inbox.isEmpty()){notified.remove(id);continue;}
                    var latest=inbox.getLast();
                    var previous=notified.put(id,latest.id());
                    if(previous==null||(!previous.equals(latest.id())&&inbox.stream().anyMatch(g->g.id().equals(previous))))
                        player.sendMessage(Component.text("♫ "+latest.name()+" хочет передать тебе «"+latest.title()+"». Входящих: "+inbox.size()+" • /volna → Моя волна"));
                }
                notified.keySet().retainAll(names.keySet());
                active.personal.updateOnline(names);
            },1L,40L);
            try{
                pocket=new Pocket(this);
                pocket.enable();
            }catch(Exception|LinkageError e){
                getLogger().log(java.util.logging.Level.SEVERE,"Не удалось включить карманное радио",e);
                closePocket();
            }
            getServer().getScheduler().runTaskTimer(this,()->{
                try {
                    station.drain(()->{if(station.current!=null){if(api.isPlayingAudio())api.stopAudio();if(pocket!=null)pocket.audio.stop();}});
                    boolean busy=api.isPlayingAudio();
                    if(pocket!=null){
                        if(!busy&&station.current!=null)pocket.audio.stop();
                        try{pocket.update();}catch(Exception|LinkageError err){
                            station.log("Карманное радио • "+err);closePocket();
                        }
                    }
                    station.tick(busy,file->{
                        var stream=new Transport(file);
                        if(!api.playAudio(stream.url(true),freq,false))return false;
                        station.transport=stream;
                        if(pocket!=null)pocket.audio.start(stream.url(false));
                        return true;
                    });
                } catch(Exception e){ station.log("Эфир: "+e.getClass().getSimpleName());getLogger().warning("Ошибка эфира "+e.getMessage()); }
            },1L,4L);
            getLogger().info("Волна • "+base+" • файлов "+station.tracks.size());
        } catch(Exception e){
            problem=e instanceof BindException?"Не удалось открыть TCP-порт. Проверьте занятость порта и локальный адрес bind. "+e.getMessage():e.toString();
            getLogger().log(java.util.logging.Level.SEVERE,problem,e);
            closePocket();
            if(station!=null){station.close();station=null;}
        }
    }
    void closePocket(){
        if(pocket!=null){
            try{pocket.close();}catch(Exception|LinkageError ex){getLogger().warning(ex.toString());}
            pocket=null;
        }
    }
    public void onDisable(){
        closePocket();
        if(station!=null){
            if(station.current!=null && api.isPlayingAudio()) api.stopAudio();
            station.close();
        }
    }
    public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(problem!=null){
            sender.sendMessage(sender.isOp()?"Волна недоступна. "+problem:"Радио недоступно. Сообщите оператору.");
            return true;
        }
        if(args.length==0 && sender instanceof Player p){
            try{
            String url=base+"/#"+
                station.login(p.getUniqueId(),p.getName(),minutes);
            p.sendMessage(Component.text("♫ Волна • Открыть сайт (личная ссылка, не пересылай)").clickEvent(ClickEvent.openUrl(url)));
            }catch(RuntimeException | LinkageError ex){
                getLogger().log(java.util.logging.Level.SEVERE,"Ошибка /volna: "+ex.getClass().getName());
                sender.sendMessage("Не удалось выдать ссылку. "+ex.getClass().getSimpleName());
            }
            return true;
        }
        if(!sender.isOp()){sender.sendMessage("Нет доступа");return true;}
        if(args.length==0||args[0].equalsIgnoreCase("status")){
            sender.sendMessage("Волна • "+base+" • готово "+station.tracks.size()+" • "+station.wav.status());
            return true;
        }
        if(args[0].equalsIgnoreCase("pocket")){
            if(pocket==null){sender.sendMessage("Карманное радио недоступно. Проверьте Plasmo Voice.");return true;}
            Player target=args.length==2?getServer().getPlayerExact(args[1]):args.length==1&&sender instanceof Player p?p:null;
            if(target==null){sender.sendMessage("/volna pocket <ник онлайн>");return true;}
            if(!target.getInventory().addItem(pocket.item()).isEmpty())sender.sendMessage("Нет места в инвентаре");
            else{
                target.sendMessage("§6Карманное радио включено. ПКМ в руке переключает звук.");
                if(sender!=target)sender.sendMessage("Радио выдано "+target.getName());
            }
            return true;
        }
        if(args.length!=1)return false;
        switch(args[0]){
            case "skip" -> {if(station.current!=null){if(api.isPlayingAudio())api.stopAudio();if(pocket!=null)pocket.audio.stop();station.current=null;}}
            case "scan" -> {station.wav.failures.clear();station.wav.dirty.set(true);sender.sendMessage("Сканирование запланировано");return true;}
            case "clear" -> station.clear();
            default -> {return false;}
        }
        sender.sendMessage("Волна • файлов "+station.tracks.size());
        return true;
    }
}
