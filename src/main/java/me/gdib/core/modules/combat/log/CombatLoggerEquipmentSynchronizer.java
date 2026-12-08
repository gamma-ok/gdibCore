package me.gdib.core.modules.combat.log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Sends the five entity-equipment packets to nearby clients after a Combat Logger
 * has been spawned. Reflection keeps the plugin source independent of a hardcoded
 * CraftBukkit revision while still using the server's native 1.8 packet classes.
 */
final class CombatLoggerEquipmentSynchronizer {

    private static final double VIEW_RANGE_SQUARED = 64.0D * 64.0D;
    private static final List<Integer> SLOTS = Arrays.asList(0, 1, 2, 3, 4);

    private final Plugin plugin;
    private boolean unavailableLogged;

    CombatLoggerEquipmentSynchronizer(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Sends hand, boots, leggings, chestplate and helmet to online players in
     * the same world and within the configured legacy entity-view range.
     *
     * @return true if at least one viewer received all five packets
     */
    boolean resend(Zombie zombie) {
        if (zombie == null || !zombie.isValid()) return false;

        try {
            String craftPackage = Bukkit.getServer().getClass().getPackage().getName();
            String revision = craftPackage.substring(craftPackage.lastIndexOf('.') + 1);
            String nmsPackage = "net.minecraft.server." + revision;
            String craftEntityPackage = craftPackage + ".entity";
            String craftInventoryPackage = craftPackage + ".inventory";

            Class<?> craftLivingClass = Class.forName(craftEntityPackage + ".CraftLivingEntity");
            Class<?> craftPlayerClass = Class.forName(craftEntityPackage + ".CraftPlayer");
            Class<?> craftItemStackClass = Class.forName(craftInventoryPackage + ".CraftItemStack");
            Class<?> nmsEntityPlayerClass = Class.forName(nmsPackage + ".EntityPlayer");
            Class<?> nmsItemStackClass = Class.forName(nmsPackage + ".ItemStack");
            Class<?> packetClass = Class.forName(nmsPackage + ".PacketPlayOutEntityEquipment");

            Object nmsZombie = craftLivingClass.getMethod("getHandle").invoke(zombie);
            int entityId = ((Number) nmsZombie.getClass().getMethod("getId").invoke(nmsZombie)).intValue();

            Method asNmsCopy = craftItemStackClass.getMethod("asNMSCopy", ItemStack.class);
            Constructor<?> packetConstructor = findPacketConstructor(packetClass, nmsItemStackClass);
            EntityEquipment equipment = zombie.getEquipment();

            Object[] nativeItems = new Object[] {
                toNative(asNmsCopy, equipment.getItemInHand()),
                toNative(asNmsCopy, equipment.getBoots()),
                toNative(asNmsCopy, equipment.getLeggings()),
                toNative(asNmsCopy, equipment.getChestplate()),
                toNative(asNmsCopy, equipment.getHelmet())
            };

            Field connectionField = findField(nmsEntityPlayerClass, "playerConnection");
            Class<?> packetBaseClass = Class.forName(nmsPackage + ".Packet");
            Method sendPacket = findSendPacketMethod(connectionField.getType(), packetBaseClass);

            World world = zombie.getWorld();
            Location zombieLocation = zombie.getLocation();
            boolean sent = false;

            for (Player viewer : world.getPlayers()) {
                if (!viewer.isOnline()) continue;
                if (viewer.getLocation().distanceSquared(zombieLocation) > VIEW_RANGE_SQUARED) continue;

                Object nmsPlayer = craftPlayerClass.getMethod("getHandle").invoke(viewer);
                Object connection = connectionField.get(nmsPlayer);

                for (int i = 0; i < SLOTS.size(); i++) {
                    Object packet = packetConstructor.newInstance(entityId, SLOTS.get(i), nativeItems[i]);
                    sendPacket.invoke(connection, packet);
                }
                sent = true;
            }
            return sent;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (!unavailableLogged) {
                unavailableLogged = true;
                plugin.getLogger().log(Level.SEVERE,
                        "CombatLog: could not send native equipment packets. "
                        + "The server's CraftBukkit/NMS implementation may differ from standard 1.8.", exception);
            }
            return false;
        }
    }

    private Object toNative(Method asNmsCopy, ItemStack item) throws ReflectiveOperationException {
        return item == null ? null : asNmsCopy.invoke(null, item.clone());
    }

    private Constructor<?> findPacketConstructor(Class<?> packetClass, Class<?> nmsItemStackClass)
            throws NoSuchMethodException {
        for (Constructor<?> constructor : packetClass.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 3
                    && parameters[0] == int.class
                    && parameters[1] == int.class
                    && parameters[2].isAssignableFrom(nmsItemStackClass)) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        throw new NoSuchMethodException("PacketPlayOutEntityEquipment(int, int, ItemStack)");
    }

    private Field findField(Class<?> type, String name) throws NoSuchFieldException {
        Class<?> current = type;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private Method findSendPacketMethod(Class<?> connectionClass, Class<?> packetClass)
            throws NoSuchMethodException {
        for (Method method : connectionClass.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals("sendPacket") && parameters.length == 1
                    && parameters[0].isAssignableFrom(packetClass)) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new NoSuchMethodException("PlayerConnection.sendPacket(Packet)");
    }
}
