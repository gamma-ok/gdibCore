package me.gdib.core.modules.lunarclient.integration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import me.gdib.core.common.text.TextFormatter;

/**
 * Optional Apollo bridge. Apollo classes are resolved reflectively so gdibCore
 * can still load when the Apollo plugin is not installed.
 */
public final class ApolloIntegration {
	public static final String PLUGIN_NAME = "Apollo-Bukkit";
	private static final String APOLLO_CLASS = "com.lunarclient.apollo.Apollo";
	private static final String NAMETAG_MODULE_CLASS = "com.lunarclient.apollo.module.nametag.NametagModule";
	private static final String NAMETAG_CLASS = "com.lunarclient.apollo.module.nametag.Nametag";
	private static final String VISIBILITY_CLASS = "com.lunarclient.apollo.module.nametag.NametagVisibilityOverride";
	private static final String LEGACY_SERIALIZER_CLASS = "net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer";

	private final Plugin plugin;
	private final TextFormatter textFormatter;
	private Object playerManager;
	private Object nametagModule;
	private Method overrideMethod;
	private Method resetMethod;
	private Method getPlayerMethod;
	private Method getPlayersMethod;
	private Object legacySerializer;
	private Method deserializeMethod;
	private boolean available;
	private boolean warned;

	public ApolloIntegration(Plugin plugin, TextFormatter textFormatter) {
		this.plugin = plugin;
		this.textFormatter = textFormatter;
	}

	public boolean initialize() {
		if (!Bukkit.getPluginManager().isPluginEnabled(PLUGIN_NAME))
			return false;
		try {
			ClassLoader loader = plugin.getClass().getClassLoader();
			Class<?> apolloClass = Class.forName(APOLLO_CLASS, true, loader);
			Object moduleManager = apolloClass.getMethod("getModuleManager").invoke(null);
			Object manager = apolloClass.getMethod("getPlayerManager").invoke(null);

			Class<?> moduleClass = Class.forName(NAMETAG_MODULE_CLASS, true, loader);
			this.nametagModule = invokeCompatible(moduleManager, "getModule", moduleClass);
			this.playerManager = manager;
			this.getPlayerMethod = findMethod(manager.getClass(), "getPlayer", UUID.class);
			this.getPlayersMethod = findMethod(manager.getClass(), "getPlayers");
			this.overrideMethod = findNamedMethod(nametagModule.getClass(), "overrideNametag", 3);
			this.resetMethod = findNamedMethod(nametagModule.getClass(), "resetNametag", 2);

			Class<?> serializerClass = Class.forName(LEGACY_SERIALIZER_CLASS, true, loader);
			this.legacySerializer = serializerClass.getMethod("legacySection").invoke(null);
			this.deserializeMethod = findMethod(serializerClass, "deserialize", String.class);
			this.available = nametagModule != null && overrideMethod != null && resetMethod != null
					&& getPlayerMethod != null && getPlayersMethod != null;
			if (!available)
				throw new IllegalStateException("Apollo Nametag API methods could not be resolved.");
			return true;
		} catch (Throwable throwable) {
			warn("Apollo was detected, but its Nametag API could not be initialized. Lunar nametags remain disabled.",
					throwable);
			return false;
		}
	}

	public boolean isAvailable() {
		return available;
	}

	/** Returns the currently registered Apollo players. */
	public Collection<?> getRegisteredPlayers() {
		if (!available)
			return java.util.Collections.emptyList();
		try {
			Object value = getPlayersMethod.invoke(playerManager);
			if (value instanceof Collection<?>)
				return (Collection<?>) value;
		} catch (Throwable throwable) {
			warn("Could not retrieve Apollo players.", throwable);
		}
		return java.util.Collections.emptyList();
	}

	public Object getApolloPlayer(UUID uuid) {
		if (!available)
			return null;
		try {
			Object value = getPlayerMethod.invoke(playerManager, uuid);
			return value instanceof Optional<?> ? ((Optional<?>) value).orElse(null) : value;
		} catch (Throwable throwable) {
			warn("Could not retrieve Apollo player " + uuid + ".", throwable);
			return null;
		}
	}

	/** Sends one target nametag to exactly one Lunar viewer. */
	public void override(Player target, Object apolloViewer, List<String> renderedLines, boolean selfView) {
		if (!available || target == null || apolloViewer == null || renderedLines == null)
			return;
		try {
			List<Object> components = new ArrayList<>(renderedLines.size());
			// Apollo renders the supplied line list in reverse visual order.
			// Keep gdibCore's formatter/YAML order intuitive (top to bottom),
			// adapting it here at the integration boundary.
			for (int index = renderedLines.size() - 1; index >= 0; index--) {
				String legacy = textFormatter.format(renderedLines.get(index));
				components.add(deserializeMethod.invoke(legacySerializer, legacy));
			}

			ClassLoader loader = plugin.getClass().getClassLoader();
			Class<?> nametagClass = Class.forName(NAMETAG_CLASS, true, loader);
			Object builder = nametagClass.getMethod("builder").invoke(null);
			invokeCompatible(builder, "lines", components);

			Class<?> visibilityClass = Class.forName(VISIBILITY_CLASS, true, loader);
			@SuppressWarnings({ "unchecked", "rawtypes" })
			Object visibility = Enum.valueOf((Class<? extends Enum>) visibilityClass.asSubclass(Enum.class),
					selfView ? "SHOWN" : "NONE");
			invokeCompatible(builder, "visibilityOverride", visibility);
			Object nametag = builder.getClass().getMethod("build").invoke(builder);
			invokeMethod(overrideMethod, nametagModule, apolloViewer, target.getUniqueId(), nametag);
		} catch (Throwable throwable) {
			warn("Could not update Lunar nametag for " + target.getName() + ".", throwable);
		}
	}

	/** Restores the target's vanilla nametag for one Lunar viewer. */
	public void reset(Player target, Object apolloViewer) {
		if (!available || target == null || apolloViewer == null)
			return;
		try {
			invokeMethod(resetMethod, nametagModule, apolloViewer, target.getUniqueId());
		} catch (Throwable throwable) {
			warn("Could not reset Lunar nametag for " + target.getName() + ".", throwable);
		}
	}

	private Object invokeCompatible(Object receiver, String name, Object argument) throws Exception {
		for (Method method : receiver.getClass().getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == 1
					&& (argument == null || method.getParameterTypes()[0].isAssignableFrom(argument.getClass()))) {
				return method.invoke(receiver, argument);
			}
		}
		throw new NoSuchMethodException(receiver.getClass().getName() + "." + name);
	}

	private Method findMethod(Class<?> type, String name, Class<?>... parameterTypes) {
		try {
			return type.getMethod(name, parameterTypes);
		} catch (NoSuchMethodException exception) {
			return null;
		}
	}

	private Method findNamedMethod(Class<?> type, String name, int parameterCount) {
		for (Method method : type.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameterCount)
				return method;
		}
		return null;
	}

	private void invokeMethod(Method method, Object receiver, Object... arguments) throws Exception {
		try {
			method.invoke(receiver, arguments);
		} catch (InvocationTargetException exception) {
			Throwable cause = exception.getCause();
			if (cause instanceof Exception)
				throw (Exception) cause;
			throw exception;
		}
	}

	private void warn(String message, Throwable throwable) {
		if (warned)
			return;
		warned = true;
		plugin.getLogger()
				.warning(message + " Cause: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
	}
}
