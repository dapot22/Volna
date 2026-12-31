package volna;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import su.plo.voice.api.server.PlasmoVoiceServer;
import java.util.*;

final class Pocket implements Listener {
    final Volna plugin;
    final NamespacedKey key;
    final PocketAudio audio;
    Pocket(Volna plugin){
        this.plugin=plugin;
        key=new NamespacedKey(plugin,"pocket_radio");
        audio=new PocketAudio(plugin.station);
    }
    void enable(){
        PlasmoVoiceServer.getAddonsLoader().load(audio);
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.addRecipe(new ShapedRecipe(key,item()).shape("  L","ICI"," R ")
            .setIngredient('L',Material.LIGHTNING_ROD).setIngredient('I',Material.IRON_INGOT)
            .setIngredient('C',Material.COMPASS).setIngredient('R',Material.REDSTONE));
    }
    void close(){
        audio.shutdown();
        Bukkit.removeRecipe(key);
        HandlerList.unregisterAll(this);
        PlasmoVoiceServer.getAddonsLoader().unload(audio);
    }
    ItemStack item(){
        var stack=new ItemStack(Material.RECOVERY_COMPASS);
        set(stack,true);
        return stack;
    }
    void set(ItemStack item,boolean on){
        var m=item.getItemMeta();
        m.getPersistentDataContainer().set(key,PersistentDataType.BYTE,(byte)(on?1:0));
        m.setMaxStackSize(1);
        m.setDisplayName("§6§lКарманное радио");
        m.setLore(List.of("§7Волна • Частота "+plugin.station.frequency,on?"§a● Включено":"§8○ Выключено",
            "§fПКМ §7• включить или выключить","§7Shift + ПКМ • сменить волну","§7F • следующий личный трек"));
        item.setItemMeta(m);
    }
    int state(ItemStack stack){
        if(stack==null||stack.getType()!=Material.RECOVERY_COMPASS||!stack.hasItemMeta())return -1;
        return stack.getItemMeta().getPersistentDataContainer().getOrDefault(key,PersistentDataType.BYTE,(byte)-1);
    }
    boolean hears(Player p){
        if(p.isDead()||p.getGameMode()==GameMode.SPECTATOR)return false;
        var inv=p.getInventory();
        if(state(inv.getItemInOffHand())==1)return true;
        for(var item:inv.getStorageContents())if(state(item)==1)return true;
        return false;
    }
    void update(){
        Set<UUID> wanted=new HashSet<>();
        for(Player p:Bukkit.getOnlinePlayers())if(hears(p))wanted.add(p.getUniqueId());
        audio.listeners(wanted);
    }
    @EventHandler(ignoreCancelled=true)
    public void swap(org.bukkit.event.player.PlayerSwapHandItemsEvent e){
        var p=e.getPlayer();
        if(state(p.getInventory().getItemInMainHand())<0)return;
        var l=plugin.station.personal.players.get(p.getUniqueId());
        if(l==null||!l.isPersonal())return;
        e.setCancelled(true);l.next(1,false);
    }
    @EventHandler(priority=EventPriority.HIGH)
    public void click(PlayerInteractEvent e){
        if(!e.getAction().name().startsWith("RIGHT_CLICK")||e.getHand()==null)return;
        Player p=e.getPlayer();
        if(e.getHand()==EquipmentSlot.OFF_HAND&&state(p.getInventory().getItemInMainHand())>=0)return;
        int prev=state(e.getItem());
        if(prev<0)return;
        e.setCancelled(true);
        if(p.isSneaking()){
            var l=plugin.station.personal.players.get(p.getUniqueId());
            if(l==null)p.sendMessage("§eСначала создай «Мою волну» на сайте /volna");
            else p.sendMessage(l.toggle()?"§bМоя волна":"§6Общая волна");
            return;
        }
        var copy=e.getItem().clone();
        set(copy,prev==0);
        p.getInventory().setItem(e.getHand(),copy);
        p.sendMessage(prev==0?"§aКарманное радио включено • "+plugin.station.frequency:"§7Карманное радио выключено");
    }
}
