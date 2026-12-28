package me.gdib.core.modules.koth.service;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.modules.koth.model.KothDefinition;
import me.gdib.core.modules.scoreboard.context.ScoreboardContext;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;

/** Owns persistent KoTH definitions and concurrent event/capture state. Main-thread only. */
public final class KothManager {
    private final ModuleContext context;
    private final me.gdib.core.common.message.MessageManager messages;
    private final File directory, idsFile;
    private final Map<Integer,KothDefinition> definitions = new LinkedHashMap<>();
    private final Map<Integer,KothEvent> events = new LinkedHashMap<>();

    private final Map<UUID,KothDefinition> wandSelections = new HashMap<>();
    private final Map<UUID,org.bukkit.Location> firstPoints = new HashMap<>();
    private KothRewardService rewardService;
    private ScoreboardContextService lastScoreboardService;
    private me.gdib.core.modules.lunarclient.marker.LocationMarkerManager lastMarkerService;
    private int nextId=1;
    public KothManager(ModuleContext context) {
        this.context=context;
        this.messages=context.getService(me.gdib.core.common.message.MessageManager.class);
        directory=new File(context.getPlugin().getDataFolder(),"modules/koth/koths");
        if(!directory.exists()&&!directory.mkdirs()) throw new IllegalStateException("Could not create KoTH KOTH directory");
        if(!directory.isDirectory()) throw new IllegalStateException("KoTH KOTH path is not a directory");
        idsFile=new File(context.getPlugin().getDataFolder(),"data/koth-ids.yml");
        if(!idsFile.getParentFile().exists()) idsFile.getParentFile().mkdirs();
        YamlConfiguration ids=YamlConfiguration.loadConfiguration(idsFile);
        nextId=Math.max(1,ids.getInt("ids.next-koth-id",1));
        if (!ids.contains("ids.next-schedule-id")) ids.set("ids.next-schedule-id", 1);
        persistIds();

        loadDefinitions();
    }
    private void loadDefinitions(){ File[] files=directory.listFiles((d,n)->n.endsWith(".yml")); if(files==null)return; Arrays.sort(files,Comparator.comparing(File::getName)); for(File f:files){try{YamlConfiguration y=YamlConfiguration.loadConfiguration(f); int id=y.getInt("id",-1); if(id<1||definitions.containsKey(id))continue; KothDefinition k=new KothDefinition(id,y.getString("name",f.getName()),f,y); definitions.put(id,k); nextId=Math.max(nextId,id+1);}catch(RuntimeException ex){context.getPlugin().getLogger().warning("[KoTH] Could not load "+f.getName()+": "+ex.getMessage());}} persistIds(); }
    public void setRewardService(KothRewardService service){this.rewardService=service;}
    public me.gdib.core.modules.clans.service.ClanService getClanService() {
        return context.getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
    }
    public PlaceholderManager getPlaceholderManager() {
        return context.getOptionalService(PlaceholderManager.class).orElse(null);
    }
    public String parsePlaceholders(Player player, String text) {
        String result = text;
        PlaceholderManager parser = getPlaceholderManager();
        if (parser != null && player != null) result = parser.parse(player, result);
        if (player != null) {
            try {
                Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                Class<?> offlinePlayer = Class.forName("org.bukkit.OfflinePlayer");
                result = (String) api.getMethod("setPlaceholders", offlinePlayer, String.class).invoke(null, player, result);
            } catch (ClassNotFoundException ignored) {
                // PlaceholderAPI is optional.
            } catch (ReflectiveOperationException exception) {
                context.getPlugin().getLogger().warning("[KoTH] Could not resolve external placeholders: " + exception.getMessage());
            }
        }
        return result;
    }
    public void giveWand(Player player, KothDefinition definition) {
        if (player == null || definition == null) return;
        org.bukkit.configuration.file.FileConfiguration cfg=context.getModuleConfig().getConfig();
        org.bukkit.Material material;
        try { material=org.bukkit.Material.valueOf(cfg.getString("settings.wand.material","GOLD_AXE").toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException ex){ material=org.bukkit.Material.GOLD_AXE; }
        org.bukkit.inventory.ItemStack item=new org.bukkit.inventory.ItemStack(material,1);
        org.bukkit.inventory.meta.ItemMeta meta=item.getItemMeta();
        meta.setDisplayName(org.bukkit.ChatColor.translateAlternateColorCodes('&',cfg.getString("settings.wand.name","&6&lKoTH Selection Wand").replace("<koth>",definition.getName()).replace("<id>",String.valueOf(definition.getId()))));
        java.util.List<String> lore=new java.util.ArrayList<>();for(String line:cfg.getStringList("settings.wand.lore"))lore.add(org.bukkit.ChatColor.translateAlternateColorCodes('&',line.replace("<koth>",definition.getName()).replace("<id>",String.valueOf(definition.getId()))));meta.setLore(lore);item.setItemMeta(meta);
        Map<Integer,org.bukkit.inventory.ItemStack> leftovers=player.getInventory().addItem(item);for(org.bukkit.inventory.ItemStack leftover:leftovers.values())player.getWorld().dropItemNaturally(player.getLocation(),leftover);wandSelections.put(player.getUniqueId(),definition);firstPoints.remove(player.getUniqueId());
    }
    public boolean isSelectionWand(Player player, org.bukkit.inventory.ItemStack item) {
        if(player==null||item==null||!wandSelections.containsKey(player.getUniqueId())||!item.hasItemMeta()||!item.getItemMeta().hasDisplayName())return false;
        String expected=org.bukkit.ChatColor.translateAlternateColorCodes('&',context.getModuleConfig().getConfig().getString("settings.wand.name","&6&lKoTH Selection Wand").replace("<koth>",wandSelections.get(player.getUniqueId()).getName()).replace("<id>",String.valueOf(wandSelections.get(player.getUniqueId()).getId())));
        return expected.equals(item.getItemMeta().getDisplayName());
    }
    public void selectPoint(Player player, org.bukkit.Location location, boolean first) {
        KothDefinition definition=wandSelections.get(player.getUniqueId());if(definition==null||location==null)return;
        if(first){firstPoints.put(player.getUniqueId(),location.clone());messages.send(player, messages.get("koth.wand.point-1"));return;}
        org.bukkit.Location point1=firstPoints.get(player.getUniqueId());if(point1==null){messages.send(player, messages.get("koth.wand.point-1-required"));return;}
        if(!point1.getWorld().equals(location.getWorld())){messages.send(player, messages.get("koth.errors.different-world"));return;}
        definition.setRegion(point1,location);firstPoints.remove(player.getUniqueId());wandSelections.remove(player.getUniqueId());messages.send(player, "koth.wand.region-saved", Collections.singletonMap("koth", definition.getName()));
    }

    public KothDefinition create(String name){ if(name==null||!name.matches("[A-Za-z0-9_-]{1,32}"))throw new IllegalArgumentException("invalid-name"); if(getByName(name)!=null)throw new IllegalArgumentException("name-taken"); int id=nextId++; File f=new File(directory,name.toLowerCase(Locale.ROOT)+".yml"); YamlConfiguration y=new YamlConfiguration(); y.set("id",id); y.set("name",name); y.set("enabled",false); y.set("capture.duration",180); y.set("capture.max-duration",1800); y.set("rewards.items",new ArrayList<>()); y.set("rewards.commands",new LinkedHashMap<>()); try{y.save(f);}catch(IOException e){throw new IllegalStateException(e);} KothDefinition k=new KothDefinition(id,name,f,y); definitions.put(id,k); persistIds(); return k; }
    public KothDefinition rename(KothDefinition k, String newName) {
        if (k == null) throw new IllegalArgumentException("Unknown KoTH.");
        if (newName == null || !newName.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("invalid-name");
        KothDefinition existing = getByName(newName);
        if (existing != null && existing.getId() != k.getId()) throw new IllegalArgumentException("name-taken");
        File destination = new File(directory, newName.toLowerCase(Locale.ROOT) + ".yml");
        if (destination.exists() && !destination.getAbsolutePath().equalsIgnoreCase(k.getFile().getAbsolutePath()))
            throw new IllegalArgumentException("name-taken");
        k.rename(newName, destination);
        if (isActive(k.getId()) && getMarkers() != null)
            getMarkers().setLocation("koth-" + k.getId(), "koth", k.getName(), k.getCenter());
        return k;
    }

    public void delete(KothDefinition k){ if(k==null)return; stop(k.getId(),false); wandSelections.values().removeIf(v->v.getId()==k.getId()); definitions.remove(k.getId()); if(!k.getFile().delete())context.getPlugin().getLogger().warning("[KoTH] Could not delete arena file "+k.getFile()); }
    public void start(KothDefinition k,int capture,int max){
        if(k==null||!k.isEnabled()||!k.hasRegion())throw new IllegalStateException("KoTH must be enabled and have a configured region.");
        if(!isReadyForEvents())throw new IllegalStateException("KoTH integrations are still initializing. Try again shortly.");
        if(events.containsKey(k.getId()))throw new IllegalStateException("This KoTH is already active.");
        if(capture<1||max<capture)throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
        org.bukkit.configuration.file.FileConfiguration cfg=context.getModuleConfig().getConfig();
        if(cfg.getBoolean("settings.active-limit.enabled",false)&&events.size()>=Math.max(1,cfg.getInt("settings.active-limit.amount",2)))throw new IllegalStateException("The active KoTH limit has been reached.");
        long now=System.currentTimeMillis(); KothEvent e=new KothEvent(k,now,capture,max); events.put(k.getId(),e);
        if(getMarkers()!=null)getMarkers().setLocation("koth-"+k.getId(),"koth",k.getName(),k.getCenter());
        broadcastTemplate("koth.start.broadcast", Collections.singletonMap("koth", k.getName()));playSound("start",null);
        for(Player p:Bukkit.getOnlinePlayers())if(k.contains(p.getLocation()))beginCapture(e,p); updateContexts();
    }
    public void stop(int id,boolean announce){ KothEvent e=events.remove(id); if(e==null)return; if(getMarkers()!=null)getMarkers().removeLocation("koth-"+id); if(announce){broadcastTemplate("koth.stop.broadcast", Collections.singletonMap("koth", e.definition.getName()));playSound("end",null);} updateContexts(); }
    private void playSound(String key,Player target){org.bukkit.configuration.file.FileConfiguration c=context.getModuleConfig().getConfig();String path="display.sounds."+key;if(!c.getBoolean(path+".enabled",true))return;try{org.bukkit.Sound sound=org.bukkit.Sound.valueOf(c.getString(path+".sound","LEVEL_UP").toUpperCase(Locale.ROOT));if(target!=null)target.playSound(target.getLocation(),sound,1.0F,1.0F);else for(Player p:Bukkit.getOnlinePlayers())p.playSound(p.getLocation(),sound,1.0F,1.0F);}catch(IllegalArgumentException ex){context.getPlugin().getLogger().warning("[KoTH] Invalid sound at "+path+": "+c.getString(path+".sound"));}}
    public void stopAllSilently(){for(Integer id:new ArrayList<>(events.keySet()))if(getMarkers()!=null)getMarkers().removeLocation("koth-"+id);events.clear();updateContexts();}
    public void beginCapture(KothEvent e,Player p){if(e.capturer!=null||p==null)return; e.capturer=p.getUniqueId();e.captureEndsAt=System.currentTimeMillis()+e.captureSeconds*1000L;sendTemplate(p, "koth.capture.started", Collections.singletonMap("koth", e.definition.getName()));playSound("capture-start",p);}
    public void leaveRegion(Player p,KothEvent e){if(e.capturer!=null&&e.capturer.equals(p.getUniqueId())){e.capturer=null;e.captureEndsAt=0;if(p.isOnline())sendTemplate(p, "koth.capture.cancelled", Collections.singletonMap("koth", e.definition.getName()));if(p.isOnline())playSound("capture-cancel",p);for(Player candidate:Bukkit.getOnlinePlayers()){if(candidate.getUniqueId().equals(p.getUniqueId()))continue;if(e.definition.contains(candidate.getLocation())){beginCapture(e,candidate);break;}}}}
    public void tick(){long now=System.currentTimeMillis(); for(KothEvent e:new ArrayList<>(events.values())){if(now>=e.endsAt){stop(e.definition.getId(),true);continue;} if(e.capturer!=null&&now>=e.captureEndsAt){Player winner=Bukkit.getPlayer(e.capturer); if(winner!=null&&winner.isOnline()&&e.definition.contains(winner.getLocation())){Map<String,String> capturedValues = new HashMap<>();
                capturedValues.put("player", winner.getName());
                capturedValues.put("koth", e.definition.getName());
                broadcastTemplate("koth.capture.completed", capturedValues, winner);
                playSound("captured",null);
                me.gdib.core.modules.statistics.service.StatsService stats=context.getOptionalService(me.gdib.core.modules.statistics.service.StatsService.class).orElse(null);
                try { if(stats!=null) stats.recordKothCapture(winner); } catch(RuntimeException ex) { context.getPlugin().getLogger().warning("[KoTH] Could not update player capture statistics: "+ex.getMessage()); }
                me.gdib.core.modules.clans.service.ClanService clans=context.getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
                me.gdib.core.modules.clans.config.ClansConfig clanConfig=context.getOptionalService(me.gdib.core.modules.clans.config.ClansConfig.class).orElse(null);
                try {
                    if (clans != null && clanConfig != null) {
                        final double points = clanConfig.getKothPoints();
                        final long xp = clanConfig.getKothXp();
                        clans.recordKothCapture(winner.getUniqueId(), points, xp, clanConfig.getBaseXp(), clanConfig.getIncreasePerLevel())
                            .whenComplete((levels, error) -> {
                                try { context.runSync(() -> {
                                    if (error != null) {
                                        context.getPlugin().getLogger().warning("[KoTH] Could not update clan capture progression: " + error.getMessage());
                                        return;
                                    }
                                    me.gdib.core.modules.clans.model.Clan updated = clans.getClanByMember(winner.getUniqueId()).orElse(null);
                                    if (updated != null) {
                                        Map<String,String> values = new HashMap<>();
                                        values.put("player", winner.getName());
                                        values.put("koth", e.definition.getName());
                                        values.put("points", String.format(Locale.US, "%.2f", points));
                                        values.put("xp", String.valueOf(xp));
                                        values.put("total_points", String.format(Locale.US, "%.2f", updated.getPoints()));
                                        broadcastClan(updated, "clans.progression.koth-capture", values);
                                        if (levels != null && levels > 0) {
                                            Map<String,String> levelValues = Collections.singletonMap("level", String.valueOf(updated.getLevel()));
                                            broadcastClan(updated, "clans.progression.level-up", levelValues);
                                        }
                                    }
                                }); } catch (RuntimeException schedulingError) {
                                    context.getPlugin().getLogger().warning("[KoTH] Could not send clan capture progression: " + schedulingError.getMessage());
                                }
                            });
                    }
                } catch(RuntimeException ex) { context.getPlugin().getLogger().warning("[KoTH] Could not update clan capture progression: "+ex.getMessage()); }
                try { if(rewardService!=null)rewardService.distribute(winner,e.definition); } catch(RuntimeException ex) { context.getPlugin().getLogger().severe("[KoTH] Reward distribution failed for "+e.definition.getName()+": "+ex.getMessage()); }
                stop(e.definition.getId(),false);}else{e.capturer=null;e.captureEndsAt=0;}}}}
    private void broadcastTemplate(String path, Map<String,String> values) {
        broadcastTemplate(path, values, null);
    }

    private void broadcastTemplate(String path, Map<String,String> values, Player placeholderSource) {
        List<String> lines = messages.getList(path);
        for (String raw : lines) {
            String line = messages.format(raw, values);
            if (placeholderSource != null) {
                line = parsePlaceholders(placeholderSource, line);
            }
            line = org.bukkit.ChatColor.translateAlternateColorCodes('&', line);
            Bukkit.broadcastMessage(line);
        }
    }

    private void sendTemplate(Player player, String path, Map<String,String> values) {
        for (String raw : messages.getList(path)) {
            String line = messages.format(raw, values);
            line = parsePlaceholders(player, line);
            player.sendMessage(line);
        }
    }

    private void broadcastClan(me.gdib.core.modules.clans.model.Clan clan, String path, Map<String,String> values) {
        PlaceholderManager parser = context.getOptionalService(PlaceholderManager.class).orElse(null);
        for (String raw : messages.getList(path)) {
            String line = messages.format(raw, values);
            for (UUID memberId : clan.getMembers().keySet()) {
                Player recipient = Bukkit.getPlayer(memberId);
                if (recipient != null && recipient.isOnline()) {
                    String personalized = parser == null ? line : parser.parse(recipient, line);
                    recipient.sendMessage(personalized);
                }
            }
        }
    }

    public void refreshIntegrations(){
        ScoreboardContextService currentScoreboards=context.getOptionalService(ScoreboardContextService.class).orElse(null);
        if(currentScoreboards!=lastScoreboardService){lastScoreboardService=currentScoreboards;if(currentScoreboards!=null)applyScoreboardContexts(currentScoreboards);}
        me.gdib.core.modules.lunarclient.marker.LocationMarkerManager currentMarkers=getMarkers();
        if(currentMarkers!=lastMarkerService){lastMarkerService=currentMarkers;if(currentMarkers!=null)syncMarkers(currentMarkers);}
    }
    private void syncMarkers(me.gdib.core.modules.lunarclient.marker.LocationMarkerManager markerManager){if(markerManager==null)return;for(KothEvent event:events.values())markerManager.setLocation("koth-"+event.definition.getId(),"koth",event.definition.getName(),event.definition.getCenter());}
    private me.gdib.core.modules.lunarclient.marker.LocationMarkerManager getMarkers(){return context.getOptionalService(me.gdib.core.modules.lunarclient.marker.LocationMarkerManager.class).orElse(null);}
    private void updateContexts(){ScoreboardContextService scoreboards=context.getOptionalService(ScoreboardContextService.class).orElse(null);lastScoreboardService=scoreboards;if(scoreboards!=null)applyScoreboardContexts(scoreboards);}
    private void applyScoreboardContexts(ScoreboardContextService scoreboards){boolean active=!events.isEmpty();for(Player p:Bukkit.getOnlinePlayers()){if(active)scoreboards.activate(p,ScoreboardContext.KOTH);else scoreboards.deactivate(p,ScoreboardContext.KOTH);}}
    public void onJoin(Player p){
        ScoreboardContextService scoreboards=context.getOptionalService(ScoreboardContextService.class).orElse(null);
        if(!events.isEmpty()&&scoreboards!=null)scoreboards.activate(p,ScoreboardContext.KOTH);
        if(!events.isEmpty())sendActiveJoinMessage(p);
        for(KothEvent e:events.values())if(e.capturer==null&&e.definition.contains(p.getLocation()))beginCapture(e,p);
    }
    private void sendActiveJoinMessage(Player player){
        me.gdib.core.common.message.MessageManager messages=context.getService(me.gdib.core.common.message.MessageManager.class);
        List<KothEvent> active=new ArrayList<>(events.values());active.sort(Comparator.comparingLong(e->e.endsAt));
        List<String> entryTemplate=messages.getList("koth.join.entry");StringBuilder entries=new StringBuilder();
        for(KothEvent event:active){org.bukkit.Location center=event.definition.getCenter();String coords=center==null?"-":center.getBlockX()+", "+center.getBlockY()+", "+center.getBlockZ();long remaining=Math.max(0,(event.endsAt-System.currentTimeMillis()+999)/1000);String time=formatDuration(remaining);for(String line:entryTemplate){if(entries.length()>0)entries.append('\n');entries.append(line.replace("<koth>",event.definition.getName()).replace("<x>",center==null?"-":String.valueOf(center.getBlockX())).replace("<y>",center==null?"-":String.valueOf(center.getBlockY())).replace("<z>",center==null?"-":String.valueOf(center.getBlockZ())).replace("<coords>",coords).replace("<time>",time));}}
        for(String line:messages.getList("koth.join.active")){String expanded=line.replace("{entries}",entries.toString());for(String part:expanded.split("\\n",-1))player.sendMessage(messages.format(part));}
    }
    private String formatDuration(long seconds){long h=seconds/3600,m=(seconds%3600)/60,s=seconds%60;return h>0?String.format(Locale.ROOT,"%02d:%02d:%02d",h,m,s):String.format(Locale.ROOT,"%02d:%02d",m,s);}
    public void onQuit(Player p){for(KothEvent e:events.values())leaveRegion(p,e);}
    /** Cancels the previous capture immediately, then evaluates the destination after Bukkit completes the teleport. */
    public void onTeleport(Player player) {
        onQuit(player);
        Bukkit.getScheduler().runTask(context.getPlugin(), () -> {
            if (player == null || !player.isOnline()) return;
            for (KothEvent event : new ArrayList<>(events.values())) {
                if (event.capturer == null && event.definition.contains(player.getLocation())) beginCapture(event, player);
            }
        });
    }
    public KothDefinition getByName(String name){if(name==null)return null;for(KothDefinition k:definitions.values())if(k.getName().equalsIgnoreCase(name))return k;return null;}
    public KothDefinition get(int id){return definitions.get(id);} public KothEvent getEvent(int id){return events.get(id);} public boolean isActive(int id){return events.containsKey(id);} public boolean isRewardStorageReady(){return rewardService==null||rewardService.isReady();}
    public boolean isReadyForEvents(){
        if(!isRewardStorageReady())return false;
        me.gdib.core.modules.clans.service.ClanService clans=context.getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
        if(clans!=null&&!clans.isReady())return false;
        return true;
    } public Collection<KothDefinition> getDefinitions(){return Collections.unmodifiableCollection(definitions.values());} public Collection<KothEvent> getEvents(){return Collections.unmodifiableCollection(events.values());}
    public KothEvent getLatestEvent(){return events.values().stream().max(Comparator.comparingLong(e->e.startedAt)).orElse(null);}
    public void persistIds(){YamlConfiguration y=YamlConfiguration.loadConfiguration(idsFile);y.set("ids.next-koth-id",nextId);if(!y.contains("ids.next-schedule-id"))y.set("ids.next-schedule-id",1);try{y.save(idsFile);}catch(IOException e){context.getPlugin().getLogger().warning("[KoTH] Could not save ID counters: "+e.getMessage());}}
    public static final class KothEvent { public final KothDefinition definition; public final long startedAt,endsAt; public final int captureSeconds,maxDurationSeconds; public UUID capturer; public long captureEndsAt; KothEvent(KothDefinition d,long start,int capture,int max){definition=d;startedAt=start;captureSeconds=capture;maxDurationSeconds=max;endsAt=start+max*1000L;} }
}
