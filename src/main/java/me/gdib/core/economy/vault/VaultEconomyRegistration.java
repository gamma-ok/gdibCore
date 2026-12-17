package me.gdib.core.economy.vault;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.economy.EconomyService;

/** Exposes gdibCore's DEFAULT economy as a Vault Economy service without linking Vault classes at startup. */
public final class VaultEconomyRegistration {
    private static final String ECONOMY_CLASS = "net.milkbowl.vault.economy.Economy";
    private final JavaPlugin plugin;
    private final EconomyService economy;
    private Class<?> economyType;
    private Object provider;

    public VaultEconomyRegistration(JavaPlugin plugin, EconomyService economy) {
        this.plugin = plugin;
        this.economy = economy;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public synchronized boolean register() {
        try {
            economyType = Class.forName(ECONOMY_CLASS, true, plugin.getClass().getClassLoader());
            RegisteredServiceProvider<?> existing = plugin.getServer().getServicesManager().getRegistration((Class) economyType);
            provider = Proxy.newProxyInstance(economyType.getClassLoader(), new Class<?>[]{economyType}, new Handler());
            plugin.getServer().getServicesManager().register((Class) economyType, provider, plugin, ServicePriority.Highest);
            if (existing != null && existing.getProvider() != null) {
                plugin.getLogger().info("Registered gdibCore DEFAULT economy with highest Vault priority; other providers remain installed.");
            } else {
                plugin.getLogger().info("Registered gdibCore DEFAULT economy as a Vault economy provider.");
            }
            return true;
        } catch (ClassNotFoundException exception) {
            plugin.getLogger().fine("Vault API is not available; internal economy remains available to gdibCore only.");
            return false;
        } catch (Exception exception) {
            plugin.getLogger().log(Level.WARNING, "Could not register gdibCore economy with Vault.", exception);
            return false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public synchronized void unregister() {
        if (economyType == null || provider == null) return;
        try { plugin.getServer().getServicesManager().unregister((Class) economyType, provider); }
        catch (Exception exception) { plugin.getLogger().log(Level.FINE, "Could not unregister Vault economy provider.", exception); }
        provider = null;
        economyType = null;
    }

    private final class Handler implements InvocationHandler {
        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("toString".equals(name)) return "gdibCore Vault Economy Provider";
            if ("hashCode".equals(name)) return System.identityHashCode(proxy);
            if ("equals".equals(name)) return proxy == (args == null ? null : args[0]);
            if ("isEnabled".equals(name)) return economy.isAvailable();
            if ("getName".equals(name)) return "gdibCore";
            if ("hasBankSupport".equals(name)) return false;
            if ("fractionalDigits".equals(name)) return economy.getFractionalDigits();
            if ("format".equals(name)) return economy.format(((Number) args[0]).doubleValue());
            if ("currencyNamePlural".equals(name)) return "dollars";
            if ("currencyNameSingular".equals(name)) return "dollar";

            if (name.startsWith("hasAccount")) return economy.hasAccount(uuid(args[0]));
            if (name.startsWith("createPlayerAccount")) {
                if (args[0] instanceof OfflinePlayer && economy instanceof me.gdib.core.economy.EconomyManager) {
                    OfflinePlayer account = (OfflinePlayer) args[0];
                    return ((me.gdib.core.economy.EconomyManager) economy).createAccount(account.getUniqueId(), account.getName());
                }
                return economy.createAccount(uuid(args[0]));
            }
            if (name.startsWith("getBalance")) return economy.getBalance(uuid(args[0]));
            if ("has".equals(name)) return economy.getBalance(uuid(args[0])) >= lastNumber(args);
            if ("depositPlayer".equals(name)) return response(economy.deposit(uuid(args[0]), lastNumber(args)));
            if ("withdrawPlayer".equals(name)) return response(economy.withdraw(uuid(args[0]), lastNumber(args)));

            if (name.toLowerCase(java.util.Locale.ROOT).contains("bank")) {
                if ("getBanks".equals(name)) return java.util.Collections.emptyList();
                return notImplementedResponse();
            }
            throw new UnsupportedOperationException("Unsupported Vault Economy method: " + name);
        }

        private double lastNumber(Object[] values) {
            if (values != null) {
                for (int i = values.length - 1; i >= 0; i--) {
                    if (values[i] instanceof Number) return ((Number) values[i]).doubleValue();
                }
            }
            throw new IllegalArgumentException("Vault economy operation did not include an amount");
        }

        private UUID uuid(Object value) {
            if (value instanceof OfflinePlayer) return ((OfflinePlayer) value).getUniqueId();
            if (value instanceof UUID) return (UUID) value;
            if (value instanceof String) {
                OfflinePlayer player = plugin.getServer().getOfflinePlayer((String) value);
                return player.getUniqueId();
            }
            throw new IllegalArgumentException("Unsupported Vault account identifier: " + value);
        }

        private Object response(me.gdib.core.economy.EconomyResult result) throws Exception {
            ClassLoader loader = economyType.getClassLoader();
            Class<?> responseClass = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, loader);
            Class<?> responseType = Class.forName("net.milkbowl.vault.economy.EconomyResponse$ResponseType", true, loader);
            Object type = Enum.valueOf((Class<Enum>) responseType, result.isSuccess() ? "SUCCESS" : "FAILURE");
            Constructor<?> constructor = responseClass.getConstructor(double.class, double.class, responseType, String.class);
            return constructor.newInstance(result.getAmount(), result.getBalance(), type, result.getMessage());
        }

        @SuppressWarnings("unchecked")
        private Object notImplementedResponse() throws Exception {
            ClassLoader loader = economyType.getClassLoader();
            Class<?> responseClass = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, loader);
            Class<?> responseType = Class.forName("net.milkbowl.vault.economy.EconomyResponse$ResponseType", true, loader);
            Object type = Enum.valueOf((Class<Enum>) responseType, "NOT_IMPLEMENTED");
            return responseClass.getConstructor(double.class, double.class, responseType, String.class)
                    .newInstance(0.0D, 0.0D, type, "Bank accounts are not supported by gdibCore.");
        }
    }
}
