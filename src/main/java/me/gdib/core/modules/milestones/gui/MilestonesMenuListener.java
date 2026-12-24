package me.gdib.core.modules.milestones.gui;

import java.util.*;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.SkullMeta;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.milestones.model.MilestoneRecord;
import me.gdib.core.modules.milestones.model.MilestoneScope;
import me.gdib.core.modules.milestones.service.MilestoneRewardService;
import me.gdib.core.modules.milestones.service.MilestonesService;

/** Config-driven milestone inventories. All inventory operations are main-thread only. */
public final class MilestonesMenuListener implements Listener {
    private final ConfigManager configs;
    private final MilestonesService milestones;
    private final MilestoneRewardService rewards;
    private final ClanService clans;
    private final MessageManager messages;
    private final org.bukkit.configuration.file.FileConfiguration moduleConfig;
    private final boolean requirePrevious;
    private final Map<UUID, Deque<MenuPage>> history = new HashMap<>();
    private final Map<UUID, MenuInventoryHolder> activeInventories = new HashMap<>();

    /** Stable identity for Milestones inventories; Bukkit inventory wrappers are not compared by reference. */
    private static final class MenuInventoryHolder implements InventoryHolder {
        final UUID playerId;
        final MenuPage page;
        private Inventory inventory;

        MenuInventoryHolder(UUID playerId, MenuPage page) {
            this.playerId = playerId;
            this.page = page;
        }

        void setInventory(Inventory inventory) { this.inventory = inventory; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class MenuPage {
        final String type, category;
        final MilestoneScope scope;
        final UUID owner;
        final int page;
        MenuPage(String type, MilestoneScope scope, UUID owner, String category, int page) {
            this.type=type; this.scope=scope; this.owner=owner; this.category=category; this.page=page;
        }
    }

    public MilestonesMenuListener(ConfigManager configs, MilestonesService milestones,
            MilestoneRewardService rewards, ClanService clans, MessageManager messages,
            org.bukkit.configuration.file.FileConfiguration moduleConfig, boolean requirePrevious) {
        this.configs=configs; this.milestones=milestones; this.rewards=rewards; this.clans=clans;
        this.messages=messages; this.moduleConfig=moduleConfig; this.requirePrevious=requirePrevious;
    }

    public void openMain(Player player) {
        if (!milestones.isReady()) { player.sendMessage(messages.get("milestones.errors.loading")); return; }
        history.remove(player.getUniqueId()); open(player, new MenuPage("main", null, null, null, 0), false);
    }

    private void open(Player player, MenuPage page, boolean remember) {
        if (remember) {
            MenuPage current = active.get(player.getUniqueId());
            if (current != null) history.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>()).push(current);
        }
        FileConfiguration menu = menuConfig();
        String path = "gui." + page.type;
        FileConfiguration pageConfig = page.type.equals("category") ? categoryConfig(page.scope, page.category) : menu;
        int rows = clamp(pageConfig.getInt(page.type.equals("category") ? "rows" : path + ".rows", page.type.equals("category") ? 6 : 3), 1, 6);
        String title = color(pageConfig.getString(page.type.equals("category") ? "title" : path + ".title", "&8Milestones"));
        MenuInventoryHolder holder = new MenuInventoryHolder(player.getUniqueId(), page);
        Inventory inventory = Bukkit.createInventory(holder, rows * 9, title);
        holder.setInventory(inventory);
        activeClaimant.set(player.getUniqueId());
        try {
            if (page.type.equals("category")) renderCategory(player, inventory, page, menu);
            else renderStatic(player, inventory, page, menu);
            fillEmptySlots(inventory, menu);
        } finally { activeClaimant.remove(); }
        // Register the new inventory before opening it. Bukkit fires InventoryCloseEvent
        // for the previous view during openInventory; the listener must not clear the
        // navigation history while the player is moving between Milestones pages.
        activeInventories.put(player.getUniqueId(), holder);
        active.put(player.getUniqueId(), page);
        player.openInventory(inventory);
    }

    private final Map<UUID, MenuPage> active = new HashMap<>();

    private void fillEmptySlots(Inventory inventory, FileConfiguration menu) {
        if (!menu.getBoolean("gui.filler.enabled", false)) return;
        Material material = material(menu.getString("gui.filler.material", "STAINED_GLASS_PANE"));
        if (material == null || material == Material.AIR) return;
        ItemStack filler = new ItemStack(material, 1, (short) menu.getInt("gui.filler.data", 15));
        ItemMeta meta = filler.getItemMeta();
        if (meta != null) {
            String name = menu.getString("gui.filler.name", " ");
            meta.setDisplayName(color(name));
            List<String> lore = menu.getStringList("gui.filler.lore");
            if (!lore.isEmpty()) {
                List<String> colored = new ArrayList<>();
                for (String line : lore) colored.add(color(line));
                meta.setLore(colored);
            }
            filler.setItemMeta(meta);
        }
        for (int slot = 0; slot < inventory.getSize(); slot++)
            if (inventory.getItem(slot) == null) inventory.setItem(slot, filler.clone());
    }

    private void renderStatic(Player player, Inventory inventory, MenuPage page, FileConfiguration menu) {
        String section = "gui." + page.type + ".items";
        ConfigurationSection items = menu.getConfigurationSection(section);
        if (items == null) return;
        for (String key : items.getKeys(false)) {
            if ((page.type.equals("player") || page.type.equals("clan"))
                    && isCategoryItem(page.type, key) && !isCategoryEnabled(page.type, key)
                    && !(page.type.equals("clan") && key.equals("koth-captures"))) continue;
            String base = section + "." + key;
            int slot = menu.getInt(base + ".slot", -1);
            if (slot < 0 || slot >= inventory.getSize()) continue;
            MilestoneRecord summaryRecord = null;
            if (page.type.equals("player") && Arrays.asList("kills", "levels", "killstreak", "playtime").contains(key))
                summaryRecord = milestones.getRecord(MilestoneScope.PLAYER, player.getUniqueId(), key);
            else if (page.type.equals("clan") && Arrays.asList("kills", "levels", "killstreak", "koth-captures").contains(key)) {
                UUID clanId = clans.getClanByMember(player.getUniqueId()).map(Clan::getUniqueId).orElse(null);
                if (clanId != null) summaryRecord = milestones.getRecord(MilestoneScope.CLAN, clanId, key);
            }
            ItemStack item = configuredItem(menu, base, player.getName(), summaryRecord);
            if (item != null) inventory.setItem(slot, item);
        }
    }

    private void renderCategory(Player player, Inventory inventory, MenuPage page, FileConfiguration menu) {
        FileConfiguration category = categoryConfig(page.scope, page.category);
        ConfigurationSection definitions = category.getConfigurationSection("milestones");
        List<Integer> ids = new ArrayList<>();
        if (definitions != null) {
            for (String key : definitions.getKeys(false)) {
                try { ids.add(Integer.parseInt(key)); } catch (NumberFormatException ignored) { }
            }
        }
        Collections.sort(ids);

        String pagination = "pagination";
        boolean paginationEnabled = category.getBoolean(pagination + ".enabled", true);
        int configuredPages = Math.max(1, category.getInt(pagination + ".pages", 1));
        int pages = paginationEnabled ? configuredPages : 1;
        int current = Math.max(0, Math.min(page.page, pages - 1));

        MilestoneRecord record = milestones.getRecord(page.scope, page.owner, page.category);
        for (Integer id : ids) {
            String base = "milestones." + id;
            int milestonePage = Math.max(1, category.getInt(base + ".page", 1));
            if (milestonePage != current + 1) continue;

            int slot = category.getInt(base + ".slot", -1);
            if (slot < 0 || slot >= 45 || slot >= inventory.getSize()) continue;

            String state = stateFor(page, record, id);
            String display = base + ".display." + state;
            ItemStack item = configuredItem(category, display, player.getName(), record);
            if (item == null) item = stateItem(menu, state);
            if (item != null) {
                applyDisplay(item, category, display, player.getName(), record);
                inventory.setItem(slot, item);
            }
        }

        // The same two slots are reused for navigation. On the first page they show
        // Back + Next, on intermediate pages Previous + Next, and on the last page
        // Previous + Close. A single-page category shows Back + Close.
        String previousPath = pagination + ".previous";
        String nextPath = pagination + ".next";
        String backPath = "navigation.back";
        String closePath = "navigation.close";
        int leftSlot = category.getInt(previousPath + ".slot",
                category.getInt(backPath + ".slot", 45));
        int rightSlot = category.getInt(nextPath + ".slot",
                category.getInt(closePath + ".slot", 53));

        if (current == 0) {
            ItemStack back = configuredItem(category, backPath, player.getName(), record);
            if (back != null && leftSlot >= 45 && leftSlot < inventory.getSize()) inventory.setItem(leftSlot, back);
        } else {
            ItemStack previous = configuredItem(category, previousPath, player.getName(), record);
            if (previous != null && leftSlot >= 45 && leftSlot < inventory.getSize()) inventory.setItem(leftSlot, previous);
        }

        if (current == pages - 1) {
            ItemStack close = configuredItem(category, closePath, player.getName(), record);
            if (close != null && rightSlot >= 45 && rightSlot < inventory.getSize()) inventory.setItem(rightSlot, close);
        } else {
            ItemStack next = configuredItem(category, nextPath, player.getName(), record);
            if (next != null && rightSlot >= 45 && rightSlot < inventory.getSize()) inventory.setItem(rightSlot, next);
        }

        String overviewPath = "navigation.overview";
        int overviewSlot = category.getInt(overviewPath + ".slot", 49);
        if (overviewSlot >= 45 && overviewSlot < inventory.getSize()) {
            ItemStack overview = configuredItem(category, overviewPath, player.getName(), record);
            if (overview != null) inventory.setItem(overviewSlot, overview);
        }
    }

    private String stateFor(MenuPage page, MilestoneRecord record, int id) {
        if (record==null || !record.isUnlocked(id)) return "locked";
        if (page.scope==MilestoneScope.PLAYER && record.isClaimed(id)) return "claimed";
        UUID claimant=activeClaimant.get();
        if (page.scope==MilestoneScope.CLAN && claimant!=null && record.hasMemberClaimed(id, claimant)) return "claimed";
        if (rewards.isAutomatic()) return "locked";
        MilestonesService.ClaimStatus status=milestones.checkClaim(page.scope,page.owner,page.category,id,
                claimant == null ? new UUID(0L,0L) : claimant, requirePrevious);
        if (status==MilestonesService.ClaimStatus.CLAIMABLE) return "available";
        if (status==MilestonesService.ClaimStatus.PREVIOUS_REQUIRED) return "pending";
        return "locked";
    }
    private final ThreadLocal<UUID> activeClaimant = new ThreadLocal<>();

    private void applyDisplay(ItemStack item, FileConfiguration config, String path, String playerName, MilestoneRecord record) {
        ItemMeta meta=item.getItemMeta(); if(meta==null)return;
        String name=config.getString(path+".name");
        if(name!=null)meta.setDisplayName(color(expand(name,playerName,record)));
        List<String> lore=config.getStringList(path+".lore");
        if(!lore.isEmpty()) {
            List<String> lines=new ArrayList<>();
            for(String line:lore)lines.add(color(expand(line,playerName,record)));
            meta.setLore(lines);
        }
        item.setItemMeta(meta);
    }

    private ItemStack stateItem(FileConfiguration menu, String state) {
        String path="gui.category.states."+state;
        Material material=material(menu.getString(path+".material"));
        if(material==null) return null;
        ItemStack item = new ItemStack(material,1,(short)menu.getInt(path+".data",0));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack configuredItem(FileConfiguration config,String path,String playerName,MilestoneRecord record) {
        Material material=material(config.getString(path+".material"));
        if(material==null) return null;
        ItemStack item=new ItemStack(material,1,(short)config.getInt(path+".data",0));
        ItemMeta meta=item.getItemMeta(); if(meta==null)return item;
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (material == Material.SKULL_ITEM && config.getInt(path + ".data", 0) == 3 && meta instanceof SkullMeta) {
            ((SkullMeta) meta).setOwner(playerName);
        }
        String name=config.getString(path+".name"); if(name!=null)meta.setDisplayName(color(expand(name,playerName,record)));
        List<String> lore=config.getStringList(path+".lore"); if(!lore.isEmpty()) {
            List<String> lines=new ArrayList<>(); for(String line:lore)lines.add(color(expand(line,playerName,record))); meta.setLore(lines);
        }
        item.setItemMeta(meta); return item;
    }

    private String expand(String input,String playerName,MilestoneRecord record) {
        int total=0,unlocked=0,claimed=0,claimable=0,pending=0;
        // Placeholders for category overview are calculated from the current record and registered IDs.
        if(record!=null) {
            Map<Integer,Long> req=milestones.getRequirements(record.getScope().name().toLowerCase(Locale.ROOT)+"-"+record.getCategory());
            total=req.size(); unlocked=record.getUnlocked().size();
            if(record.getScope()==MilestoneScope.PLAYER) claimed=record.getClaimed().size();
            else { UUID id=activeClaimant.get(); if(id!=null) for(Integer milestone:req.keySet()) if(record.hasMemberClaimed(milestone,id))claimed++; }
            if (!rewards.isAutomatic()) {
                for(Integer id:req.keySet()) if(record.isUnlocked(id)) {
                    UUID claimant=activeClaimant.get();
                    MilestonesService.ClaimStatus status=milestones.checkClaim(record.getScope(),record.getOwnerId(),record.getCategory(),id,
                            claimant==null?new UUID(0L,0L):claimant,requirePrevious);
                    if(status==MilestonesService.ClaimStatus.CLAIMABLE)claimable++; else if(status==MilestonesService.ClaimStatus.PREVIOUS_REQUIRED)pending++;
                }
            }
        }
        return input.replace("<player>",playerName).replace("<unlocked>",String.valueOf(unlocked)).replace("<total>",String.valueOf(total))
                .replace("<claimed>",String.valueOf(claimed)).replace("<claimable>",String.valueOf(claimable)).replace("<pending>",String.valueOf(pending));
    }

    @EventHandler public void onClick(InventoryClickEvent event) {
        if(!(event.getWhoClicked() instanceof Player))return;
        Player player=(Player)event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder rawHolder = top.getHolder();
        if (!(rawHolder instanceof MenuInventoryHolder)) return;
        MenuInventoryHolder holder = (MenuInventoryHolder) rawHolder;
        UUID playerId = player.getUniqueId();
        if (!holder.playerId.equals(playerId) || activeInventories.get(playerId) != holder) return;
        MenuPage page = holder.page;
        // Cancel every click while a Milestones view is open, including clicks in the
        // player's bottom inventory. Only configured top-inventory slots run actions.
        event.setCancelled(true);
        if(event.getRawSlot()<0 || event.getRawSlot()>=top.getSize())return;
        int slot=event.getRawSlot();
        if(page.type.equals("category")) {
            FileConfiguration category=categoryConfig(page.scope,page.category);
            ConfigurationSection defs=category.getConfigurationSection("milestones");
            boolean paginationEnabled = category.getBoolean("pagination.enabled", true);
            int pages = paginationEnabled ? Math.max(1, category.getInt("pagination.pages", 1)) : 1;
            int current = Math.max(0, Math.min(page.page, pages - 1));
            if(defs!=null) for(String key:defs.getKeys(false)) {
                int id; try{id=Integer.parseInt(key);}catch(NumberFormatException ex){continue;}
                // Milestone slots are intentionally reused across pages. Resolve clicks
                // only against milestones rendered on the currently open page.
                int milestonePage = Math.max(1, category.getInt("milestones." + id + ".page", 1));
                if (milestonePage != current + 1) continue;
                if(category.getInt("milestones."+id+".slot",-1)!=slot)continue;
                activeClaimant.set(player.getUniqueId());
                String state=stateFor(page,milestones.getRecord(page.scope,page.owner,page.category),id);
                activeClaimant.remove();
                if("available".equals(state)) {
                    rewards.claimAsync(player,page.scope,page.owner,page.category,id,clanName(player)).whenComplete((result,error)->Bukkit.getScheduler().runTask(plugin(),()->{
                        if(!player.isOnline())return;
                        if (error==null && result==MilestoneRewardService.Result.SUCCESS)
                            player.sendMessage(messages.get("milestones.rewards.claimed", Collections.singletonMap("milestone", String.valueOf(id))));
                        else if (error == null && result == MilestoneRewardService.Result.INVENTORY_FULL)
                            player.sendMessage(messages.get("milestones.gui.inventory-full"));
                        else player.sendMessage(messages.get("milestones.gui.claim-failed"));
                        refresh(player);
                    }));
                } else if ("pending".equals(state)) player.sendMessage(messages.get("milestones.rewards.pending"));
                else if ("claimed".equals(state)) player.sendMessage(messages.get("milestones.rewards.already-claimed"));
                else player.sendMessage(messages.get("milestones.rewards.locked"));
                return;
            }
            String pagination = "pagination";
            int leftSlot = category.getInt(pagination + ".previous.slot",
                    category.getInt("navigation.back.slot", 45));
            int rightSlot = category.getInt(pagination + ".next.slot",
                    category.getInt("navigation.close.slot", 53));

            if (slot == leftSlot) {
                if (current == 0) back(player);
                else open(player, new MenuPage("category", page.scope, page.owner, page.category, current - 1), false);
                return;
            }
            if (slot == rightSlot) {
                if (current == pages - 1) {
                    player.closeInventory();
                    active.remove(player.getUniqueId());
                    history.remove(player.getUniqueId());
                } else {
                    open(player, new MenuPage("category", page.scope, page.owner, page.category, current + 1), false);
                }
                return;
            }
        } else {
            FileConfiguration menu=menuConfig(); ConfigurationSection items=menu.getConfigurationSection("gui."+page.type+".items");
            if(items==null)return;
            for(String key:items.getKeys(false)) if(menu.getInt("gui."+page.type+".items."+key+".slot",-1)==slot) {
                String action=menu.getString("gui."+page.type+".items."+key+".action",""); handleAction(player,page,action); return;
            }
        }
    }

    private void handleAction(Player player,MenuPage current,String action) {
        if("close".equals(action)){player.closeInventory();active.remove(player.getUniqueId());history.remove(player.getUniqueId());return;}
        if("back".equals(action)){back(player);return;}
        if("open-player".equals(action)){open(player,new MenuPage("player",null,null,null,0),true);return;}
        if("open-clan".equals(action)){if(clans.getClanByMember(player.getUniqueId()).isPresent())open(player,new MenuPage("clan",null,null,null,0),true);else player.sendMessage(messages.get("milestones.errors.no-clan"));return;}
        if(action.startsWith("open-player-")||action.startsWith("open-clan-")) {
            MilestoneScope scope=action.startsWith("open-player-")?MilestoneScope.PLAYER:MilestoneScope.CLAN;
            String category=action.substring(action.indexOf('-',5)+1);
            if (!isCategoryEnabled(scope==MilestoneScope.PLAYER?"player":"clan", category)) return;
            UUID owner=scope==MilestoneScope.PLAYER?player.getUniqueId():clans.getClanByMember(player.getUniqueId()).map(Clan::getUniqueId).orElse(null);
            if(owner!=null)open(player,new MenuPage("category",scope,owner,category,0),true);
        }
    }
    private void back(Player player){Deque<MenuPage> stack=history.get(player.getUniqueId());if(stack==null||stack.isEmpty()){openMain(player);return;}open(player,stack.pop(),false);}
    private void refresh(Player player){MenuPage page=active.get(player.getUniqueId());if(page!=null)open(player,page,false);}
    private boolean isCategoryEnabled(String side, String category) {
        return moduleConfig.getBoolean("categories." + side + "." + category, false);
    }

    private boolean isCategoryItem(String side, String key) {
        return side.equals("player")
                ? Arrays.asList("kills", "levels", "killstreak", "playtime").contains(key)
                : Arrays.asList("kills", "levels", "killstreak", "koth-captures").contains(key);
    }
    private String clanName(Player player){return clans.getClanByMember(player.getUniqueId()).map(Clan::getName).orElse("");}
    private FileConfiguration menuConfig(){return configs.getConfig("modules/milestones/menus.yml");}
    private FileConfiguration categoryConfig(MilestoneScope scope,String category){return configs.getConfig("modules/milestones/"+(scope==MilestoneScope.PLAYER?"player":"clan")+"/"+category+".yml");}
    private org.bukkit.plugin.Plugin plugin(){return Bukkit.getPluginManager().getPlugin("gdibCore");}
    private Material material(String value){if(value==null)return null;try{return Material.valueOf(value.toUpperCase(Locale.ROOT));}catch(IllegalArgumentException ex){return null;}}
    private String color(String value){return value==null?"":value.replace('&','§');}
    private int clamp(int value,int min,int max){return Math.max(min,Math.min(max,value));}

    @EventHandler public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        InventoryHolder rawHolder = event.getView().getTopInventory().getHolder();
        if (rawHolder instanceof MenuInventoryHolder) {
            MenuInventoryHolder holder = (MenuInventoryHolder) rawHolder;
            if (holder.playerId.equals(player.getUniqueId())
                    && activeInventories.get(player.getUniqueId()) == holder) event.setCancelled(true);
        }
    }

    @EventHandler public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player)) return;
        Player player = (Player) event.getPlayer();
        UUID playerId = player.getUniqueId();
        InventoryHolder rawHolder = event.getInventory().getHolder();
        if (rawHolder instanceof MenuInventoryHolder) {
            MenuInventoryHolder holder = (MenuInventoryHolder) rawHolder;
            if (holder.playerId.equals(playerId) && activeInventories.get(playerId) == holder) {
                activeInventories.remove(playerId);
                active.remove(playerId);
                history.remove(playerId);
            }
        }
    }
}
