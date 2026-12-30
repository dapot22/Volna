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
            getServer().getScheduler().runTaskTimer(this,()->{
                try {
                    station.drain(()->{if(station.current!=null && api.isPlayingAudio())api.stopAudio();});
                    station.tick(api.isPlayingAudio(),file->api.playAudio(file,freq,false));
                } catch(Exception e){ station.log("Эфир: "+e.getClass().getSimpleName());getLogger().warning("Ошибка эфира "+e.getMessage()); }
            },1L,4L);
            getLogger().info("Волна • "+base+" • файлов "+station.tracks.size());
        } catch(Exception e){
            problem=e instanceof BindException?"Не удалось открыть TCP-порт. Проверьте занятость порта и локальный адрес bind. "+e.getMessage():e.toString();
            getLogger().log(java.util.logging.Level.SEVERE,problem,e);
            if(station!=null){station.close();station=null;}
        }
    }
    public void onDisable(){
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
        if(args.length!=1)return false;
        switch(args[0]){
            case "skip" -> {if(station.current!=null){if(api.isPlayingAudio())api.stopAudio();station.current=null;}}
            case "scan" -> {station.wav.failures.clear();station.wav.dirty.set(true);sender.sendMessage("Сканирование запланировано");return true;}
            case "clear" -> station.clear();
            default -> {return false;}
        }
        sender.sendMessage("Волна • файлов "+station.tracks.size());
        return true;
    }
}




